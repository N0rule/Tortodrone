package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import org.tortodrone.core.world.MonsterCatalog;
import org.tortodrone.core.world.SceneCollision;
import org.tortodrone.core.world.SceneContent;

/**
 * Bug #8: a spawned monster plays its creation animation and can fight.
 *
 * <p>The catalogue used to export only a monster's attacks, so a wave or GM spawn carried no
 * {@code health}, {@code speed} or {@code activate-time} and arrived inert. The shared catalogue
 * now carries the same native stat block a placement does, and every creation path starts the
 * monster in the native spawning activity (3) so the client plays the creation animation.
 *
 * <p>The stock {@code particle/fx_spawn_monster} model is a client render of that activity; there
 * is no server effect config for it, so nothing here claims to fire one.
 */
public final class MonsterSpawnStatsTest {
    private MonsterSpawnStatsTest() {}

    public static void main(String[] args) throws Exception {
        var catalog = MonsterCatalog.load(Path.of("content/monsters"));

        // The catalogue contract: every spawnable type carries the native stats its config authors.
        var specs = catalog.types().values().stream()
                .filter(type -> type.spec() != null && !type.spec().isEmpty())
                .toList();
        check(specs.size() > 200, "the catalogue still exports the roster: " + specs.size());
        for (var type : specs) {
            check(
                    type.spec().containsKey("export-refused") == false,
                    type.id() + " exported a refusal instead of a type");
            check(Float.parseFloat(type.spec().get("health")) > 0, type.id() + " carries native health");
            // Native Monster.health is "(if no healthScale)": five configs author a fixed pool.
            check(
                    type.spec().containsKey("health-scale")
                            || Float.parseFloat(type.spec().get("health")) > 0,
                    type.id() + " keeps either the scale that produced its health or its fixed pool");
            check(Float.parseFloat(type.spec().get("speed")) >= 0, type.id() + " carries native speed");
            check(type.spec().containsKey("targeted-speed"), type.id() + " carries native targeted speed");
            // Native monsters that spawn through a script author activate-time 0; the rest hold
            // a real delay, and only those start in the spawning activity.
            check(
                    Integer.parseInt(type.spec().get("activate-time")) >= 0,
                    type.id() + " carries the native activation delay");
            check(
                    type.spec().get("native-type").equals("com.threerings.projectx.dungeon.data.actor.Monster"),
                    type.id() + " spawns as a native monster");
        }
        check(
                specs.stream().anyMatch(type -> type.id().equals("almirian_crusader")),
                "a named type survives the export by id");

        // A wave/generator spawn reaches the same creation path: activity 3 and real stats.
        var placed = scene(new String[] {"Character/NPC/Monster/Undead/Soldier/Soldier of Almire/Soldier of Almire"});
        var monsters = placed.actors().stream()
                .filter(actor -> actor.entity() != null
                        && "Monster".equals(actor.entity().kind()))
                .toList();
        check(monsters.size() == 1, "one catalogue-built monster is placed: " + monsters.size());
        var monster = monsters.getFirst();
        check(monster.activity() == 3, "a spawned monster starts in the native spawning activity");
        check(
                monster.entity().health() > 0,
                "a spawned monster has health, not 0: " + monster.entity().health());
        check(
                monster.entity().speed() > 0,
                "a spawned monster can move: " + monster.entity().speed());

        // The GM path builds its spec straight from the catalogue, so it must agree field for field.
        var admin = scene(new String[0]);
        int created = admin.spawnMonsters("almirian_crusader", 0, 0, 0, 1, 0, 1000);
        check(created == 1, "the GM spawn creates one monster: " + created);
        var spawned = admin.actors().stream()
                .filter(actor -> actor.entity() != null
                        && "Monster".equals(actor.entity().kind()))
                .toList()
                .getFirst();
        check(spawned.activity() == 3, "an admin spawn starts in the native spawning activity");
        check(
                spawned.entity().health() == monster.entity().health(),
                "an admin spawn and a placed monster share one health pool");
        check(spawned.config().name().equals(monster.config().name()), "both paths use the catalogue's actor config");
        System.out.println(
                "PASS: every catalogue monster carries health, speed and activate-time, and both the placement"
                        + " and GM creation paths start it in the native spawning activity");
    }

    /** Bare terrain holding the catalogue spec as a placement, as a generator child would. */
    private static SceneEntities scene(String[] configs) throws Exception {
        var catalog = MonsterCatalog.load(Path.of("content/monsters"));
        var entries = new java.util.ArrayList<SceneContent.Entry>();
        for (int index = 0; index < configs.length; index++) {
            var fields = new TreeMap<>(catalog.fields(catalog.resolveSpawnable(configs[index])));
            entries.add(
                    new SceneContent.Entry("m" + index, index * 2f, 0, 0, new SceneContent.Spec(Map.copyOf(fields))));
        }
        return new SceneEntities(
                new SceneContent(List.copyOf(entries), Map.of()),
                SceneWeaponsTest.openTerrain(),
                SceneCollision.empty(),
                new Random(7),
                true,
                1000,
                catalog);
    }
}
