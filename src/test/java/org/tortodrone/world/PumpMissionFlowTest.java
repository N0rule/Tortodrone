package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.*;
import java.util.*;
import java.util.function.Supplier;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.*;
import org.tortodrone.resources.ContentManager;

/** Pumping Up is completed by Konway's authored tour, not an elevator: the scene entry
 *  starts the conversation, response jumps reach the next panel, and the last response
 *  settles the mission and returns the knight to Haven. */
public final class PumpMissionFlowTest {
    private static final String CONVERSATION = "@conversation/Mission/Rank/Pumping Up B";

    public static void main(String[] args) throws Exception {
        var content = ContentManager.load(Path.of("."));
        var registry = SceneRegistry.create(content);
        var run = registry.missionRoute("pumping_up", 1, 1, "EASY");
        check(
                run != null
                        && run.floors().size() == 1
                        && run.source().id() == 28906
                        && run.current().conversation()
                        && run.exitKey().isEmpty(),
                "Pumping Up is a single conversation floor with no elevator");
        check(run.destination().town() && run.arrival().id() == 1, "a conversation completion returns to Haven");

        var map = content.scenes().scene(28906);
        var conversation = map.content().conversations().get(CONVERSATION);
        check(
                conversation != null && conversation.initial().equals("part 2a"),
                "the scene carries the archived tour conversation");
        var grant = conversation.nodes().get("part 9b").responses().getFirst();
        check(
                grant.destination().isEmpty() && "pumping_up".equals(SceneActions.completesMission(grant.action())),
                "the tour ends on the mission-granting response");
        var jumps = new TreeMap<String, String>();
        for (var node : conversation.nodes().entrySet())
            for (var response : node.getValue().responses()) {
                if (response.action() == null) continue;
                var targets = SceneActions.jumps(response.action());
                for (var target : targets)
                    check(
                            conversation.nodes().containsKey(target),
                            "every authored jump reaches a node of the same graph: " + target);
                if (!targets.isEmpty())
                    jumps.put(node.getKey(), targets.iterator().next());
            }
        check(
                jumps.equals(new TreeMap<>(Map.of(
                        "part 2a", "part 3a",
                        "part 3a", "part 4a",
                        "part 4a", "part 5a",
                        "part 5a", "part 6a",
                        "part 6a", "part 7a",
                        "part 7a", "part 8a",
                        "part 9a", "part 2a"))),
                "each tour panel jumps forward and the restart returns to the start: " + jumps);

        // Real scene entry 2044 starts the tour; response 9a's authored zero delay delivers
        // the restart jump through the same scene tick that serves the live client.
        var instance = new SceneRegistry.Instance(7001, 0, map);
        var simulation = instance.simulation();
        int stamp = SceneClock.now();
        var owner = simulation.join(
                new ActorState(
                        21,
                        1001,
                        "Fixture",
                        0,
                        stamp,
                        map.spawnX(),
                        map.spawnY(),
                        0,
                        0,
                        0,
                        new StarterCatalog.Model("Character/PC/Default", Map.of())),
                snapshot -> {});
        try {
            owner.enter();
            // The scene tick owns the occupant list; wait for the first publication so the
            // guard's Activator resolves to this knight, exactly as it does in play.
            await(() -> simulation.entities.occupants().isEmpty() ? null : Boolean.TRUE);
            var entry = map.content().entries().stream()
                    .filter(e -> e.key().equals("2044") && e.spec().fields().containsKey("action"))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("Pumping Up spawn guard is missing"));
            check(
                    simulation
                            .entities
                            .actions()
                            .perform(
                                    SceneActions.parse(entry.spec().text("action", "")),
                                    stamp,
                                    "entry:2044",
                                    "actor:21"),
                    "the spawn-area guard accepts the authored tour");
            var opened = await(owner::takeConversation);
            check(
                    opened != null && opened.definition() == conversation,
                    "the guard opens the scene's own tour conversation");
            var source = opened.source();
            check(owner.conversationStart(opened.definition(), source), "the opening knight owns the tour dialog");
            check(
                    owner.conversationResponse(conversation, "part 9a", 0, source),
                    "the restart response runs in the scene");
            var jump = await(owner::takeJump);
            check(
                    jump != null && jump.node().equals("part 2a"),
                    "the authored delay delivers the restart jump to the open dialog");
            check(
                    owner.conversationResponse(conversation, "part 9b", 0, source),
                    "the final response runs in the scene");
            var cleared = await(owner::takeConversation);
            check(cleared != null && cleared.definition() == null, "the final response closes the tour panel");
            var completed = await(owner::takeCompletion);
            check(
                    completed != null && completed.missionId().equals("pumping_up"),
                    "the scene reports the Pumping Up completion to the session");
            check(owner.takeCompletion() == null, "the completion is delivered once");
        } finally {
            owner.close();
        }
        check(simulation.playerCount() == 0, "the flow leaves no joined knight");

        System.out.println("PASS: Pumping Up tour start, authored jumps, final settlement and Haven return");
    }

    /** Scene actions run on the scene tick, so effects are taken after their authored delay. */
    private static <T> T await(Supplier<T> take) throws InterruptedException {
        long deadline = System.nanoTime() + 3_000_000_000L;
        T value;
        while ((value = take.get()) == null && System.nanoTime() < deadline) Thread.sleep(5);
        return value;
    }
}
