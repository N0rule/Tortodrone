package org.tortodrone.storage;

import static org.tortodrone.support.TestWire.check;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.util.*;
import org.tortodrone.account.Passwords;
import org.tortodrone.character.*;
import org.tortodrone.core.character.Knight;
import org.tortodrone.core.character.WorldProfile;
import org.tortodrone.support.PostgresFixture;

/**
 * PostgreSQL baseline, deployment exclusion, ordered steps and refusal of schemas this build
 * did not create.
 *
 * <p>There is no legacy conversion: a schema either carries this build's marker at the latest
 * version or it is left untouched and refused.
 */
public final class DatabaseSchemaTest {
    public static void main(String[] args) throws Exception {
        PostgresFixture.ensure();
        Path home = Files.createTempDirectory("tortodrone-schema-");
        try {
            Path current = home.resolve("current");
            var db = new Database(current, false);
            check(
                    Database.SCHEMA_VERSION == SchemaMigrations.LATEST && version(db) == SchemaMigrations.LATEST,
                    "a fresh schema starts at the latest version");
            check("tortodrone".equals(marker(db)), "a fresh schema carries the project marker");
            check(
                    db.read(c -> {
                                try (var s = c.createStatement();
                                        var r = s.executeQuery(
                                                "SELECT COUNT(*) FROM schema_migrations WHERE version=1")) {
                                    r.next();
                                    return r.getInt(1);
                                }
                            })
                            == 1,
                    "the baseline is recorded once");
            check(
                    db.read(c -> indexes(c)
                            .containsAll(List.of(
                                    "inventory_items_world",
                                    "town_mail_world",
                                    "town_mail_auction",
                                    "town_sprites_world",
                                    "town_harnesses_world",
                                    "currency_events_world",
                                    "item_events_world",
                                    "account_events_account",
                                    "town_auction_bids_world",
                                    "town_auctions_seller",
                                    "town_auctions_bidder",
                                    "mail_campaign_deliveries_world"))),
                    "the baseline carries the lookup and foreign-key indexes");
            db.create("Alice", new Passwords.Protection(new byte[16], new byte[32]), true);
            var characters = new CharacterStore(db, 1, "Alice");
            var knight = characters.create(new Knight(
                    0,
                    "Saved-Knight",
                    "Gear/Helm/Spiral Sallet (Blue)",
                    "Gear/Armor/Spiral Culet (Blue)",
                    null,
                    null,
                    "Blue",
                    1,
                    2,
                    0,
                    0));
            var profile = characters.worldProfile(knight.name(), 1);
            check(
                    profile.items().size() == 5
                            && profile.items().stream().allMatch(WorldProfile.Item::bound)
                            && Arrays.stream(profile.equipment())
                                            .filter(id -> id != 0)
                                            .count()
                                    == 5,
                    "direct schema creates exactly one equipped bound starter kit");
            try (var reopened = new Database(current, false)) {
                check(
                        reopened.worldProfile(1, 1, 1).equals(profile),
                        "a second server process opens the same schema and rows");
            }

            // One running deployment per schema: the second process is refused before it writes.
            Path locked = home.resolve("locked");
            try (var owner = new Database(locked, true)) {
                try {
                    new Database(locked, true);
                    throw new AssertionError("Second deployment acquired the schema");
                } catch (IOException expected) {
                    check(
                            expected.getMessage().contains("Another server already uses PostgreSQL schema"),
                            "the deployment refusal names the schema");
                }
                check(owner.list().isEmpty(), "the owning deployment stays usable");
            }
            try (var afterRelease = new Database(locked, true)) {
                check(afterRelease.list().isEmpty(), "the schema opens after the owner stops");
            }

            // A schema created by something else, or at an unknown version, is left untouched.
            Path foreign = home.resolve("foreign");
            try (var other = new Database(foreign, false)) {
                other.write(c -> {
                    try (var s = c.createStatement()) {
                        s.execute("UPDATE metadata SET value='other-server' WHERE key='application'");
                    }
                    return null;
                });
            }
            refused(
                    () -> new Database(foreign, false),
                    "not created by this build",
                    "a schema without this build's marker is refused");

            Path newer = home.resolve("newer");
            try (var ahead = new Database(newer, false)) {
                ahead.write(c -> {
                    try (var s = c.createStatement()) {
                        s.execute("UPDATE schema_migrations SET version=" + (SchemaMigrations.LATEST + 1));
                    }
                    return null;
                });
            }
            refused(
                    () -> new Database(newer, false),
                    "Unsupported PostgreSQL schema",
                    "an unknown or newer schema version is refused");
            try (var untouched = Raw.open(newer)) {
                check(
                        untouched.queryInt("SELECT version FROM schema_migrations") == SchemaMigrations.LATEST + 1,
                        "refusal never rewrites the stored version");
            }

            // Ordered steps above the stored version run once, in order, and are recorded.
            Path migration = home.resolve("migration");
            var ordered = new Database(migration, false);
            var order = new ArrayList<Integer>();
            ordered.write(c -> {
                SchemaMigrations.apply(
                        c,
                        SchemaMigrations.LATEST,
                        List.of(
                                new SchemaMigrations.Migration(
                                        SchemaMigrations.LATEST + 1,
                                        "next",
                                        connection -> order.add(SchemaMigrations.LATEST + 1)),
                                new SchemaMigrations.Migration(
                                        SchemaMigrations.LATEST + 2,
                                        "later",
                                        connection -> order.add(SchemaMigrations.LATEST + 2))));
                return null;
            });
            check(
                    order.equals(List.of(SchemaMigrations.LATEST + 1, SchemaMigrations.LATEST + 2)),
                    "ordered steps run above the stored version");
            check(
                    ordered.read(c -> recordedVersions(c))
                            .equals(List.of(
                                    SchemaMigrations.BASELINE,
                                    SchemaMigrations.LATEST + 1,
                                    SchemaMigrations.LATEST + 2)),
                    "each applied step is recorded");
            refused(
                    () -> ordered.write(c -> {
                        SchemaMigrations.apply(
                                c, 1, List.of(new SchemaMigrations.Migration(2, "duplicate", connection -> {})));
                        return null;
                    }),
                    "Database operation failed",
                    "a migration row cannot be recorded twice");
            ordered.close();

            // The operator backup is a pg_dump snapshot; it needs the client tools.
            Path backup = home.resolve("backups/taken.dump");
            if (Tools.available()) {
                db.backup(backup);
                check(Files.size(backup) > 0, "the backup snapshot is written");
                refused(() -> db.backup(backup), "already exists", "a backup never overwrites an existing file");
            } else {
                System.out.println("SKIP: pg_dump is not installed; backup verification was not run");
            }

            // Obsolete property files have no reader, importer or automatic development account.
            Path properties = home.resolve("properties");
            Files.createDirectories(properties.resolve("accounts"));
            Path savedProfile = properties.resolve("accounts/1.properties");
            Files.writeString(savedProfile, "obsolete profile");
            check(
                    new Database(properties, false).list().isEmpty()
                            && Files.readString(savedProfile).equals("obsolete profile"),
                    "property files have no reader, importer or automatic development account");
            db.close();
            System.out.println(
                    "PASS: PostgreSQL baseline, marker, ordered steps, deployment exclusion, unknown-schema refusal and no property import");
        } finally {
            try (var paths = Files.walk(home)) {
                for (var path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }

    private static Set<String> indexes(Connection c) throws SQLException {
        var names = new HashSet<String>();
        try (var s = c.createStatement();
                var r = s.executeQuery("SELECT indexname FROM pg_indexes WHERE schemaname=current_schema()")) {
            while (r.next()) names.add(r.getString(1));
        }
        return names;
    }

    private static List<Integer> recordedVersions(Connection c) throws SQLException {
        var versions = new ArrayList<Integer>();
        try (var s = c.createStatement();
                var r = s.executeQuery("SELECT version FROM schema_migrations ORDER BY version")) {
            while (r.next()) versions.add(r.getInt(1));
        }
        return versions;
    }

    private static String marker(Database db) throws IOException {
        return db.read(c -> {
            try (var s = c.createStatement();
                    var r = s.executeQuery("SELECT value FROM metadata WHERE key='application'")) {
                return r.next() ? r.getString(1) : null;
            }
        });
    }

    private static int version(Database db) throws IOException {
        return db.read(c -> {
            try (var s = c.createStatement();
                    var r = s.executeQuery("SELECT version FROM schema_migrations ORDER BY version DESC LIMIT 1")) {
                r.next();
                return r.getInt(1);
            }
        });
    }

    private static void refused(Operation operation, String message, String label) throws Exception {
        try {
            operation.run();
            throw new AssertionError(label + ": accepted");
        } catch (IOException expected) {
            check(expected.getMessage().contains(message), label + ": " + expected.getMessage());
        }
    }

    @FunctionalInterface
    interface Operation {
        void run() throws Exception;
    }

    /** Raw connection to the same derived schema, for state a live repository must not expose. */
    private record Raw(java.sql.Connection connection) implements AutoCloseable {
        static Raw open(Path directory) throws SQLException {
            var config = StorageConfig.forDirectory(directory);
            var connection = DriverManager.getConnection(config.url(), config.username(), config.password());
            try (var s = connection.createStatement()) {
                s.execute("SET search_path TO " + config.schema());
            }
            return new Raw(connection);
        }

        int queryInt(String sql) throws SQLException {
            try (var s = connection.createStatement();
                    var r = s.executeQuery(sql)) {
                r.next();
                return r.getInt(1);
            }
        }

        @Override
        public void close() throws SQLException {
            connection.close();
        }
    }

    /** pg_dump lookup shared with the engine's default. */
    private static final class Tools {
        private Tools() {}

        static boolean available() {
            String executable = System.getenv("TORTODRONE_PG_DUMP");
            if (executable != null && !executable.isBlank()) return Files.isExecutable(Path.of(executable));
            var path = System.getenv("PATH");
            if (path == null) return false;
            for (String entry : path.split(java.io.File.pathSeparator)) {
                if (entry.isBlank()) continue;
                if (Files.isExecutable(Path.of(entry, "pg_dump"))) return true;
            }
            return false;
        }
    }
}
