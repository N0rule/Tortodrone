package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.Path;
import java.util.*;
import org.tortodrone.core.world.SceneClock;
import org.tortodrone.resources.ContentManager;

/** The Crash Site Knight Squad holds at its spawns until the ambush strip's "start knights"
 * trigger signals activate, then waits its authored 500 ms and walks to its waypoints. */
public final class CrashSiteSquadTest {
    private static final String SQUAD = "Character/Scripted/Missions/Tutorial/Final Test/Knight Squad/Spiral Knight";

    public static void main(String[] args) throws Exception {
        var map = ContentManager.load(Path.of(".")).scenes().scene(398);
        var entities = new SceneEntities(map.content(), map.collision(), map.staticCollision());
        int stamp = SceneClock.now() + 100;
        entities.advance(stamp, List.of());
        var spawn = positions(entities);
        check(spawn.size() == 3, "three squad knights are placed: " + spawn.size());
        for (int t = 50; t <= 5000; t += 50) entities.advance(stamp + t, List.of());
        check(positions(entities).equals(spawn), "the squad holds at its spawns before the ambush strip fires");
        var signal =
                SceneEntities.class.getDeclaredMethod("signal", String.class, String.class, int.class, String.class);
        signal.setAccessible(true);
        int fired = stamp + 5000;
        signal.invoke(entities, "actor_sksquad_1", "activate", fired, "entry:3287");
        for (int t = 50; t <= 450; t += 50) entities.advance(fired + t, List.of());
        check(positions(entities).equals(spawn), "the authored 500 ms wait follows the activate signal");
        for (int t = 500; t <= 8000; t += 50) entities.advance(fired + t, List.of());
        var moved = positions(entities);
        check(
                moved.keySet().equals(spawn.keySet())
                        && moved.entrySet().stream().allMatch(e -> !e.getValue().equals(spawn.get(e.getKey()))),
                "every squad knight walks after the wait");
        // Live wire: the squad stops exactly on waypoint_sk1/sk2/sk3.
        var goals = Set.of(List.of(10.5f, 60.5f), List.of(12.5f, 59.5f), List.of(14.5f, 60.5f));
        check(new HashSet<>(moved.values()).equals(goals), "the squad stops on its authored waypoints: " + moved);
        leavingSquad(map);
        System.out.println(
                "PASS: Crash Site Knight Squad holds until the ambush activate signal, waits 500 ms, walks to its waypoints, and the end-knights spawn walks off with the current MOVING flag");
    }

    /** The Giant's end-knights handler destroys the fighting squad and spawns the same actors
     *  tagged sk_squad_2 with goal waypoint_sk4; the spawn handler's activate signal starts them. */
    private static void leavingSquad(org.tortodrone.core.world.MapScene map) throws Exception {
        var entities = new SceneEntities(map.content(), map.collision(), map.staticCollision());
        var signal =
                SceneEntities.class.getDeclaredMethod("signal", String.class, String.class, int.class, String.class);
        signal.setAccessible(true);
        int stamp = SceneClock.now() + 100;
        entities.advance(stamp, List.of());
        signal.invoke(entities, "replace knightsa", "activate", stamp + 1000, "entry:3316");
        entities.advance(stamp + 1050, List.of());
        signal.invoke(entities, "end knights", "activate", stamp + 1100, "actor:3306");
        entities.advance(stamp + 1150, List.of());
        signal.invoke(entities, "door end", "open", stamp + 1200, "actor:3306");
        signal.invoke(entities, "door hidden", "open", stamp + 1200, "actor:3267");
        var spawned = new TreeMap<Integer, List<Float>>();
        for (var actor : entities.actors())
            if (actor.config().name().equals(SQUAD)) spawned.put(actor.id(), List.of(actor.x(), actor.y()));
        check(spawned.size() == 3, "end knights spawns the three leaving squad members: " + spawned);
        boolean movingFlag = false;
        float farthest = 60;
        for (int t = 150; t <= 30_000; t += 50) {
            entities.advance(stamp + 1150 + t, List.of());
            for (var actor : entities.actors()) {
                if (!actor.config().name().equals(SQUAD)) continue;
                if (actor.y() > 62 && (actor.flags() & 4) != 0) movingFlag = true;
                farthest = Math.max(farthest, actor.y());
            }
        }
        var ended = positions(entities);
        check(
                ended.keySet().equals(spawned.keySet())
                        && ended.entrySet().stream()
                                .allMatch(e -> e.getValue().get(1)
                                        > spawned.get(e.getKey()).get(1) + 20)
                        && farthest > 90,
                "the leaving squad walks north toward waypoint_sk4: " + ended);
        check(movingFlag, "the leaving squad publishes the current client's MOVING flag (4) while walking");
    }

    private static Map<Integer, List<Float>> positions(SceneEntities entities) {
        var result = new TreeMap<Integer, List<Float>>();
        for (var actor : entities.actors())
            if (actor.config().name().equals(SQUAD)) result.put(actor.id(), List.of(actor.x(), actor.y()));
        return result;
    }
}
