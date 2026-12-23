package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.Path;
import java.util.List;
import org.tortodrone.core.world.SceneActions;
import org.tortodrone.core.world.SceneClock;
import org.tortodrone.resources.ContentManager;

/**
 * Crash Site conversations and the ambush sensor, checked against capture 2026-12-23 scene 398.
 *
 * <p>Rhendon's meetup response turns {@code rhendonCam} off after the final panel and the same
 * placed Rhendon answers repeat talks with the one-node {@code Tutorial/Rhendon Meetup 2} text.
 * The ambush strip plays its warden conversation once, so it must not replay during the Giant
 * fight.
 */
public final class CrashSiteTutorialFixesTest {
    public static void main(String[] args) throws Exception {
        var map = ContentManager.load(Path.of(".")).scenes().scene(398);
        var content = map.content();

        var meetup = content.conversations().get("@conversation/Tutorial/Rhendon Meetup");
        check(meetup != null, "the meetup conversation is bound");
        var closing = meetup.nodes().get("part 2a").responses().get(0);
        check(
                closing.action() instanceof SceneActions.Signal signal
                        && signal.tag().equals("rhendonCam")
                        && signal.name().equals("next"),
                "the meetup close sends rhendonCam next " + closing.action());

        var repeat = content.conversations().get("Character/NPC/Rescue Camp/Rhendon, Crash 1");
        check(repeat != null, "the placed Crash Rhendon has a repeat interaction");
        check(
                repeat.nodes().size() == 1
                        && repeat.initial().equals("part 1a")
                        && repeat.nodes().get("part 1a").message().equals("m.tut_intro4_1a")
                        && repeat.name().equals("n.tut_intro4"),
                "repeat talks play the one-node Tutorial/Rhendon Meetup 2 text in Rhendon's name");

        var entities = new SceneEntities(content, map.collision(), map.staticCollision());
        entities.advance(SceneClock.now() + 100, List.of());
        SceneEntity rhendon = null;
        for (var actor : entities.entityValues())
            if (actor.config.name().equals("Character/NPC/Rescue Camp/Rhendon, Crash 1")) rhendon = actor;
        check(rhendon != null && rhendon.interactive, "the placed Crash Rhendon accepts an interaction");

        var ambush = content.entries().stream()
                .filter(entry -> entry.key().equals("3280")
                        && entry.spec().text("handler-index", "").equals("0"))
                .findFirst()
                .orElseThrow();
        var action = SceneActions.rule(ambush).action();
        check(
                action instanceof SceneActions.Limited limited
                        && limited.limit() == 1
                        && limited.action() instanceof SceneActions.Sequence sequence
                        && sequence.actions().size() == 2
                        && limited.otherwise() instanceof SceneActions.Sequence ignored
                        && ignored.actions().isEmpty(),
                "the ambush intersect sensor admits its authored sequence once and no-ops on re-entry: " + action);

        System.out.println(
                "PASS: Crash Site meetup camera-off, Rhendon repeat talk, and the one-shot ambush sensor match the captured scene");
    }
}
