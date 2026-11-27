package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.Path;
import java.util.List;
import org.tortodrone.core.world.InteractionState;
import org.tortodrone.protocol.SessionCodec;
import org.tortodrone.resources.ContentManager;

/** The imported Mission Lobby serves its authored console and station kinds.
 *
 * <p>Bug report #23 saw a lobby with nothing to use. The stock scene 351 places two station actors
 * (a mission vendor and the alchemy machine) and one {@code Dynamic/Misc/Interact Node/Force Client
 * Action (No Limit)} console whose {@code Command} parameter is {@code mission}. The import now
 * binds those, and the console's press is answered with the client's own
 * {@code forceClientAction("mission")} -- the native command the lobby's mission menu tab needs.
 */
public final class MissionLobbyConsoleTest {
    public static void main(String[] args) throws Exception {
        var content = ContentManager.load(Path.of("."));
        var registry = SceneRegistry.create(content);
        var lobby = registry.catalog().scene(351);
        check(!lobby.town() && lobby.kind().equals("level"), "the Mission Lobby is an authored level");
        check(
                registry.missionRoute("shadow_beast", 1, 1, "MEDIUM").type().equals("LOBBY"),
                "the mission route starts on its authored LOBBY floor");

        var console = lobby.content().entries().stream()
                .filter(entry -> entry.key().equals("950"))
                .findFirst()
                .orElseThrow();
        check(
                console.spec().text("interaction-action", "").equals("Interact"),
                "the stock mission console keeps its native Interact prompt");
        check(
                console.spec().text("interaction-command", "").equals("mission"),
                "the console forces the client's own mission command");
        check(
                console.spec().fields().containsKey("interaction-graph") == false,
                "a force-client-action node carries no invented server graph");

        var entities = new SceneEntities(lobby.content(), lobby.collision(), lobby.staticCollision());
        var prompt = entities.interaction(0.08804348f, 6.204165f, 3.1415927f);
        check(
                prompt != null && prompt.action().equals("Interact") && prompt.actorId() > 0,
                "standing on the console yields the native interact prompt");
        var source = entities.actor(prompt.actorId());
        check(
                source != null && console.key().equals(source.entity().key()),
                "the prompt belongs to the authored console entry");
        check(
                "mission".equals(entities.controllerCommand(source.id())),
                "the served console names its controller command");

        var codec = new SessionCodec(content.items());
        var frame = new String(
                codec.controllerAction(1001, "mission", source), java.nio.charset.StandardCharsets.ISO_8859_1);
        check(frame.contains("forceClientAction"), "the action is the native forceClientAction message");
        check(
                frame.contains("com.threerings.tudey.config.ClientActionConfig$ControllerAction"),
                "the payload is the native ControllerAction config");
        check(frame.contains("mission"), "the command travels as its own string");
        check(
                new String(
                                codec.placedControllerAction(1001, "mission", "950"),
                                java.nio.charset.StandardCharsets.ISO_8859_1)
                        .contains("com.threerings.tudey.data.EntityKey$Entry"),
                "a placed prop sources the action with its native entry key");
        boolean refused = false;
        try {
            codec.controllerAction(1001, "options", source);
        } catch (java.io.IOException expected) {
            refused = true;
        }
        check(refused, "a command outside the client's dispatch list is refused");

        check(
                InteractionState.CONTROLLER_COMMANDS.contains("mission"),
                "the client's dispatch list admits the lobby's mission command");
        check(
                registry.town().station("Shop/Mission/Items 0-1").kind().equals("OpenShop")
                        && registry.town().station("Shop/Haven/Alchemy").kind().equals("OpenCrafter"),
                "the lobby's vendor and alchemy actors resolve their authored station kinds");
        var placedStations = lobby.content().entries().stream()
                .filter(entry -> entry.spec().fields().containsKey("town-kind"))
                .map(entry -> entry.spec().text("town-kind", ""))
                .sorted()
                .toList();
        check(
                placedStations.equals(List.of("OpenCrafter", "OpenShop")),
                "the imported lobby binds exactly its two station kinds: " + placedStations);
        System.out.println(
                "PASS: the Mission Lobby's stock console forces the mission command and its vendor/alchemy actors keep their station kinds");
    }
}
