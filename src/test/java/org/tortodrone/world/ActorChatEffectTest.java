package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.util.*;
import org.tortodrone.core.Json;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.core.world.FireCatalog;
import org.tortodrone.core.world.SceneActions;
import org.tortodrone.core.world.SceneContent;
import org.tortodrone.core.world.SceneEffect;
import org.tortodrone.protocol.SessionCodec;
import org.tortodrone.support.TestWire;

/**
 * A native {@code DungeonActionConfig$ActorChat} is the only speech-bubble mechanism the stock
 * client has: it renders an {@code ActorChatEffect} on the actor the effect targets.
 *
 * <p>The installed client authors it as {@code bundle}, {@code style}, {@code speaker},
 * {@code message} and a {@code TargetConfig}, so this pins the exported graph, the speaker
 * resolution and the exact streamed record (base effect fields, then {@code _bundle},
 * {@code _speaker}, {@code _message} and the
 * {@code ProjectXActorSpriteConfig$BalloonStyle} ordinal). Only three stock actor configs carry
 * one today and none of them is placed by a bundled floor, so the scene half is pinned on
 * synthetic geometry: a sensor-driven sequence, and Razwog's shape of a handler that lives on the
 * actor itself and runs when the knight presses interact.
 */
public final class ActorChatEffectTest {
    private static final StarterCatalog.Model CONFIG = new StarterCatalog.Model("Feedback/Actor Chat", Map.of());

    public static void main(String[] args) throws Exception {
        var chat = chat(Builder.source("m.razwog_defeated", "EMOTE"));
        check(chat.bundle().equals("mission") && chat.speaker().isEmpty(), "authored bundle and empty speaker");
        check(chat.message().equals("m.razwog_defeated") && chat.style().equals("EMOTE"), "message and balloon style");
        check(chat.target().mode().equals("source") && chat.target().tag().isEmpty(), "source target retained");
        check(SceneEffect.Chat.style("EMOTE") == 3 && SceneEffect.Chat.style("HELP") == 0, "client balloon ordinals");
        var shout = chat(Builder.tagged("boss", "m.imposto_attack", "SHOUT"));
        check(
                shout.target().mode().equals("tagged") && shout.target().tag().equals("boss"),
                "tagged speaker selection");
        // Refusals: an unnamed message, an unknown balloon, another effect config and a missing
        // bundle cannot be guessed into a bubble.
        for (var invalid : List.of(
                Builder.source("", "TALK"),
                Builder.source("m.some_key", "WHISPER"),
                Builder.source("m.some_key", "TALK").config("Basic"),
                Builder.source("m.some_key", "TALK").bundle(" "))) {
            try {
                SceneActions.parse(invalid.graph());
                throw new AssertionError("Invalid native actor chat admitted: " + invalid.graph());
            } catch (java.io.IOException expected) {
            }
        }

        // Synthetic geometry: a native sensor trigger runs the chat sequence when a knight enters,
        // so the source is the authored entry and the tagged speaker is the marker that carries it.
        String graph = Json.stringify(Map.of(
                "kind",
                "sequence",
                "stopOnFailure",
                false,
                "actions",
                List.of(
                        Builder.source("m.razwog_defeated", "EMOTE").action(),
                        Builder.tagged("boss", "m.imposto_attack", "SHOUT").action())));
        var area = new SceneContent.Entry(
                "10",
                0,
                0,
                0,
                new SceneContent.Spec(Map.of(
                        "config", "Fixture/Area",
                        "kind", "SceneTrigger",
                        "handler-index", "0",
                        "event", "signal-start",
                        "watch-tag", "area",
                        "signal", "intersection",
                        "scene-sensor", "true",
                        "sensor-mask", "4",
                        "radius", ".4",
                        "action", graph)));
        var boss = new SceneContent.Entry(
                "20",
                2,
                0,
                0,
                new SceneContent.Spec(
                        Map.of("config", "Fixture/Marker", "kind", "SceneAnchor", "source-tags", "boss")));
        var nativeChat = new SceneContent.Entry(
                "30",
                4,
                0,
                0,
                new SceneContent.Spec(Map.of(
                        "config",
                        "Fixture/Stranger",
                        "kind",
                        "Stranger",
                        "native-type",
                        "com.threerings.projectx.data.actor.Stranger",
                        "source-key",
                        "30",
                        "handler-index",
                        "0",
                        "interaction-graph",
                        Json.stringify(
                                Builder.source("m.razwog_defeated", "EMOTE").action()))));
        var content = new SceneContent(List.of(area, boss, nativeChat), Map.of());
        var scene = new SceneEntities(content, SceneWeaponsTest.openTerrain());
        var peer = new SceneEntities(content, SceneWeaponsTest.openTerrain());
        var chats = new ArrayList<String>();
        scene.chats((bubble, config, source, stamp) -> {
            check(config.equals(CONFIG), "native chat effect reference");
            chats.add(bubble.speaker()
                    + "|"
                    + bubble.message()
                    + "|"
                    + bubble.style()
                    + "|"
                    + (source.entity() != null && source.entity().entrySource()
                            ? "entry:" + source.entity().key()
                            : "actor:" + source.id())
                    + "|"
                    + stamp);
        });
        scene.advance(1000, List.of(player(21, 0)));
        peer.advance(1000, List.of());
        check(
                chats.equals(List.of(
                        "|m.razwog_defeated|3|entry:10|1000", "n.impostoclaus|m.imposto_attack|2|entry:20|1000")),
                "source and tagged speakers each receive one bubble: " + chats);
        check(
                peer.actors().stream()
                        .map(actor -> actor.config().name())
                        .toList()
                        .equals(List.of("Fixture/Stranger")),
                "the peer scene holds the placed actor and no chat state");
        scene.advance(1200, List.of(player(21, 0)));
        check(chats.size() == 2, "a held intersection repeats neither the chat nor its sound");

        // Razwog's bubble is not a conversation step: the installed config keeps it in an
        // Interaction handler on the actor itself, with a Source target. The actor placement
        // carries that graph, so pressing interact on the actor speaks as the actor.
        chats.clear();
        var stranger = scene.actors().stream()
                .filter(actor -> actor.config().name().equals("Fixture/Stranger"))
                .findFirst()
                .orElseThrow();
        check(scene.interactActor(stranger.id(), 21, 1500), "the actor-carried interaction graph runs");
        scene.advance(1500, List.of(player(21, 0)));
        check(
                chats.equals(List.of("|m.razwog_defeated|3|actor:1000000000|1500")),
                "interacting with an actor speaks its own bubble: " + chats);
        chats.clear();
        check(!scene.interactActor(stranger.id(), 99, 1600), "only a knight in the scene may interact");
        scene.advance(1600, List.of(player(21, 0)));
        check(chats.isEmpty(), "a stranger's interaction speaks nothing");
        wire(chat(Builder.tagged("boss", "m.imposto_attack", "SHOUT")));
        System.out.println(
                "PASS: native actor chat -> SceneActions target -> SceneEffect chat payload, with balloon ordinals,"
                        + " source and tagged speaker resolution, refusals, the actor-carried interaction graph,"
                        + " streamed ActorChatEffect bytes and scene isolation (synthetic geometry)");
    }

    /** The streamed record: base effect fields, then the four balloon fields the client reads. */
    private static void wire(SceneActions.ActorChat action) throws Exception {
        var chat = new SceneEffect.Chat(
                action.bundle(), action.speaker(), action.message(), SceneEffect.Chat.style(action.style()));
        var wire = new TestWire();
        var in = wire.frame(new SessionCodec()
                .sceneDelta(
                        2114,
                        3002,
                        0,
                        (short) 30,
                        88,
                        41300,
                        (short) 50,
                        List.of(),
                        List.of(),
                        new int[0],
                        Map.of(),
                        false,
                        List.of(new SceneEffect(7, CONFIG, 41300, 1.5f, -2.5f, 0.25f, 0, 42, null, chat)),
                        List.of()));
        check(wire.type(in).equals(TestWire.NET + "EventNotification") && in.readShort() == -1, "network envelope");
        check(wire.type(in).equals("com.threerings.tudey.dobj.SceneDeltaEvent"), "scene delta event");
        in.readInt();
        in.readInt();
        in.readInt();
        in.readShort();
        in.readInt();
        in.readInt();
        in.readShort();
        in.readShort();
        in.readShort();
        check(in.readBoolean() && in.readInt() == 0, "no actor removals");
        check(
                wire.type(in).equals("[Lcom.threerings.tudey.data.effect.Effect;") && in.readInt() == 1,
                "effect array carries the chat");
        check(
                wire.type(in).equals("com.threerings.projectx.dungeon.data.effect.ActorChatEffect"),
                "ActorChatEffect class, not the base Effect");
        check(
                wire.type(in).equals("com.threerings.config.ConfigReference")
                        && in.readShort() == -1
                        && in.readUTF().equals("Feedback/Actor Chat")
                        && wire.type(in).equals("com.threerings.config.ArgumentMap")
                        && in.readInt() == 0,
                "stock Feedback/Actor Chat entry reference without arguments");
        check(in.readInt() == 41300, "chat timestamp");
        check(
                wire.type(in).equals("com.threerings.tudey.data.EntityKey$Actor") && in.readInt() == 42,
                "chat target is the speaking actor");
        check(
                wire.type(in).equals("com.threerings.math.Vector2f")
                        && in.readFloat() == 1.5f
                        && in.readFloat() == -2.5f,
                "chat translation");
        check(in.readFloat() == 0.25f && in.readInt() == 0, "chat rotation and shared client oid");
        check(
                in.readBoolean()
                        && in.readUTF().equals("mission")
                        && in.readBoolean()
                        && in.readUTF().equals("n.impostoclaus"),
                "message bundle and speaker key");
        check(in.readBoolean() && in.readUTF().equals("m.imposto_attack"), "message key");
        check(
                wire.type(in).equals("com.threerings.projectx.config.ProjectXActorSpriteConfig$BalloonStyle")
                        && in.readUnsignedByte() == 2,
                "SHOUT balloon style ordinal");
        check(!in.readBoolean() && !in.readBoolean(), "untitled chat balloon flags");
        TestWire.end(in);
    }

    private static SceneActions.ActorChat chat(Builder builder) throws java.io.IOException {
        return (SceneActions.ActorChat) SceneActions.parse(builder.graph());
    }

    /** The exported graph shape the scene exporter writes for one ActorChat action. */
    private static final class Builder {
        private String mode = "source", tag = "", speaker = "", message, style, bundle = "mission";
        private String config = "Feedback/Actor Chat";

        static Builder source(String message, String style) {
            var builder = new Builder();
            builder.message = message;
            builder.style = style;
            return builder;
        }

        static Builder tagged(String tag, String message, String style) {
            var builder = source(message, style);
            builder.mode = "tagged";
            builder.tag = tag;
            builder.speaker = "n.impostoclaus";
            return builder;
        }

        Builder config(String value) {
            config = value;
            return this;
        }

        Builder bundle(String value) {
            bundle = value;
            return this;
        }

        Map<String, Object> action() throws java.io.IOException {
            var spec = new LinkedHashMap<String, Object>();
            spec.put("kind", "actor-chat");
            spec.put("config", FireCatalog.modelJson(new StarterCatalog.Model(config, Map.of())));
            spec.put("bundle", bundle);
            spec.put("style", style);
            spec.put("speaker", speaker);
            spec.put("message", message);
            spec.put("target", Map.of("mode", mode, "tag", tag));
            return spec;
        }

        String graph() throws java.io.IOException {
            return Json.stringify(action());
        }
    }

    private static ActorState player(int id, float x) {
        return new ActorState(
                id, 1001, "Fixture", 0, 1000, x, 0, 0, 0, 0, new StarterCatalog.Model("Player", Map.of()));
    }
}
