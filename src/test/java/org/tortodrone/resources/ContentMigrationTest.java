package org.tortodrone.resources;

import static org.tortodrone.support.TestWire.check;

import java.io.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.util.*;
import org.tortodrone.core.Yaml;
import org.tortodrone.support.ContentFixture;

public final class ContentMigrationTest {
    public static void main(String[] args) throws Exception {
        Path home = Files.createTempDirectory("tortodrone-migration-");
        try {
            Path root = home.resolve("old"), candidate = home.resolve("candidate");
            ContentFixture.copy(ContentFixture.path(""), root.resolve("defaults"));
            lap("fixture copy");
            Files.move(root.resolve("defaults/maps/advanced_training"), root.resolve("defaults/maps/294"));
            Path data = root.resolve("data");
            Files.createDirectories(data.resolve("keys"));
            Files.writeString(data.resolve("tortodrone.db"), "sentinel: resolver must not open SQLite");
            Files.writeString(data.resolve("keys/private.pk8"), "sentinel private key");
            Files.writeString(data.resolve("server.properties"), "server-port=47699\n");
            Files.writeString(data.resolve("server.lock"), "");
            var original = bytes(root);
            lap("hash every source file");
            var old = MigrationPackLoader.load(root);
            lap("load the old pack");
            try (var channel = FileChannel.open(data.resolve("server.lock"), StandardOpenOption.WRITE);
                    var lock = channel.lock()) {
                failure(() -> ContentMigration.migrate(root, candidate, null));
                check(!Files.exists(candidate), "locked source cannot publish a candidate");
            }
            ContentMigration.migrate(root, candidate, null);
            lap("migrate to a candidate");
            unchanged(original, root);
            lap("compare every source byte");
            var converted = ContentManager.load(candidate);
            lap("load the candidate content");
            var oldStats = old.scenes().scene(294).content().stats();
            var migratedStats = converted.scenes().scene(294).content().stats();
            for (var stat : oldStats.entrySet())
                if (stat.getKey().startsWith("gear."))
                    check(
                            stat.getValue().equals(migratedStats.getOrDefault(stat.getKey(), 0f)),
                            "migration preserves imported equipment stat: " + stat.getKey());
            check(
                    converted.items().entries().equals(old.items().entries())
                            && converted
                                    .weapons()
                                    .weapons()
                                    .equals(old.weapons().weapons())
                            && converted.fires().entries().equals(old.fires().entries()),
                    "migration preserves every item and weapon graph");
            check(
                    converted.town().recipes().size() == old.town().recipes().size()
                            && converted
                                    .petFires()
                                    .entries()
                                    .equals(old.petFires().entries()),
                    "Town and pet data are never dropped from legacy layouts");
            check(
                    !Files.exists(candidate.resolve("data"))
                            && Files.readString(candidate.resolve("config/server.yml"))
                                    .contains("47699"),
                    "candidate contains config/content only and preserves listener settings");
            failure(() -> ContentMigration.migrate(root, candidate, null));
            unchanged(original, root);
            failure(() -> ContentManager.load(root));
            Files.createDirectories(root.resolve("content/custom/packs/unselected"));
            Files.writeString(root.resolve("content/custom/packs/unselected/owner"), "review me");
            failure(() -> ContentMigration.migrate(root, home.resolve("conflict"), null));
            check(
                    !Files.exists(home.resolve("conflict")),
                    "unselected custom content requires explicit conflict review");
            // Import a real, compatible training fixture into a deployment where that native ID
            // is absent. The original ID and models are retained; only the folder name changes.
            var portals = Yaml.read(candidate.resolve("content/maps/town/haven/portals.yml"));
            var triggers = Yaml.map(portals.get("portals"), "portals");
            triggers.entrySet().removeIf(e -> {
                try {
                    return Yaml.map(e.getValue(), "portal").get("destination").equals("scene_294");
                } catch (IOException invalid) {
                    throw new UncheckedIOException(invalid);
                }
            });
            Path portalFile = candidate.resolve("content/maps/town/haven/portals.yml");
            Files.delete(portalFile);
            Yaml.write(portalFile, portals);
            ContentFixture.delete(candidate.resolve("content/maps/training/scene_294"));
            MapImport.install(ContentFixture.path("maps/advanced_training"), candidate, "imported_training", null);
            long imported = System.nanoTime();
            check(
                    ContentManager.load(candidate).scenes().scene(294).version() == 359
                            && Files.exists(
                                    candidate.resolve("content/maps/training/imported_training/npcs/konway.yml")),
                    "validated compatible map imports without a content pack");
            System.out.printf(
                    Locale.ROOT,
                    "  phase %-28s %.2fs%n",
                    "load after map import",
                    (System.nanoTime() - imported) / 1e9);
            check(
                    Files.readString(candidate.resolve(
                                    "content/maps/training/imported_training/native/import-report.txt"))
                            .contains("Supported actors="),
                    "import reports supported and unresolved behavior explicitly");
            Path importedMechanics = candidate.resolve("content/maps/training/imported_training/mechanics.yml");
            check(
                    !Files.exists(importedMechanics)
                            || Yaml.map(Yaml.read(importedMechanics).get("properties"), "import mechanics")
                                    .keySet()
                                    .stream()
                                    .noneMatch(k -> k.startsWith("status.")),
                    "map import keeps effective status defaults out of map-local mechanics");
            failure(() -> MapImport.install(
                    ContentFixture.path("maps/advanced_training"), candidate, "imported_training", null));
            failure(() ->
                    MapImport.install(ContentFixture.path("maps/advanced_training"), candidate, "../escape", null));
            System.out.println(
                    "PASS: migration retains catalogs/Town/pets, source data and config bytes; conflicts/locks/destinations refused; compatible native import validates and publishes once");
        } finally {
            ContentFixture.delete(home);
        }
    }

    /**
     * Phase timing. This program is the longest in the gate (348 s on the reference
     * machine) and the suite can only report its total, so each expensive step says what
     * it cost: the answer to "why is migration slow" has to come from the program, not
     * from a guess about where a whole-content copy or a parse lands.
     */
    private static final long START = System.nanoTime();

    private static long last = START;

    private static void lap(String what) {
        long now = System.nanoTime();
        System.out.printf(Locale.ROOT, "  phase %-28s %.2fs%n", what, (now - last) / 1e9);
        last = now;
    }

    private static Map<Path, byte[]> bytes(Path root) throws IOException {
        var out = new HashMap<Path, byte[]>();
        try (var paths = Files.walk(root)) {
            for (Path p : paths.filter(Files::isRegularFile).toList())
                out.put(root.relativize(p), Files.readAllBytes(p));
        }
        return out;
    }

    private static void unchanged(Map<Path, byte[]> before, Path root) throws IOException {
        for (var e : before.entrySet())
            check(
                    Arrays.equals(e.getValue(), Files.readAllBytes(root.resolve(e.getKey()))),
                    "source bytes unchanged: " + e.getKey());
    }

    private interface Action {
        void run() throws Exception;
    }

    private static void failure(Action action) throws Exception {
        try {
            action.run();
            throw new AssertionError("Invalid migration/import accepted");
        } catch (IOException expected) {
        }
    }
}
