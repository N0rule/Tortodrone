package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.util.*;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.core.world.SceneClock;
import org.tortodrone.core.world.SceneContent;
import org.tortodrone.core.world.SceneConversation;

/**
 * A native {@code ProjectXHandlerConfig$Interaction} on a plain prop: the placeable entry is the
 * prompt target and its authored graph runs for the knight that pressed interact.
 *
 * <p>Not a stand-in for the imported recon module on scene 337 (that proof is its import report
 * plus the graphical run); this pins the runtime contract on synthetic geometry.
 */
public final class SceneInteractionTest {
    public static void main(String[] args) throws Exception {
        var terrain = SceneWeaponsTest.openTerrain();
        int now = SceneClock.now() + 100;
        var player = new ActorState(
                431,
                1431,
                "Codex-Knight",
                0,
                now,
                4.4f,
                0,
                0,
                0,
                0,
                new StarterCatalog.Model("Character/PC/Default", Map.of()));
        var content = new SceneContent(
                List.of(
                        forced("4923", 20, 0, "activate"),
                        interaction(
                                "3977",
                                5,
                                0,
                                "{\"kind\":\"conversation\",\"id\":\"@conversation/Fixture Codex\","
                                        + "\"activator\":true}")),
                Map.of(),
                conversations(),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of());
        var entities = new SceneEntities(content, terrain);
        entities.tickPlayers(List.of(player));

        var prompt = entities.interaction(4.4f, 0, 0);
        check(prompt != null, "a knight standing at the prop sees an interaction prompt");
        check(
                prompt.action().equals("Interact") && prompt.entryKey().equals("3977") && prompt.actorId() == 0,
                "the prompt addresses the native placeable entry, not an invented actor");
        check(entities.interaction(5, 6, 0) == null, "a knight several units away sees no prop prompt");
        check(
                entities.interaction(4.4f, 0, 0, 431, 0) != null,
                "the carried-key scan keeps the prop prompt for a knight with empty hands");

        var delivered = new ArrayList<SceneConversation>();
        entities.conversations((conversation, source, stamp, target) -> {
            delivered.add(conversation);
            return target == 431;
        });
        check(entities.interact("3977", 431, now), "pressing interact accepts the authored prop graph");
        check(delivered.isEmpty(), "the graph runs on the scene tick, never inside the request");
        entities.advance(now, List.of(player));
        check(
                delivered.size() == 1 && delivered.getFirst().actor().equals("@conversation/Fixture Codex"),
                "the graph opens the authored conversation for the activator");
        check(!entities.interact("3977", 999, now), "a knight outside the scene is refused");
        entities.advance(now, List.of(player));
        check(delivered.size() == 1, "a knight that is not in the scene starts no conversation");
        check(!entities.interact("1234", 431, now), "an address with no interaction point is refused");
        // The recon module carries only a graph, so its entry forces no client command. A plain
        // Optional could not answer that null and threw out of the delivery loop instead.
        check(
                entities.controllerCommand("3977") == null,
                "a prop with no ForceClientAction answers no controller command");
        check(
                "activate".equals(entities.controllerCommand("4923")),
                "a prop with a ForceClientAction answers its authored command");

        loaderRefusals();
        stationBindings();
        System.out.println(
                "PASS: native prop interaction prompt, entry target, authored graph and conversation delivery"
                        + " (synthetic geometry)");
    }

    /** A native craft station is a prop: its own action data is the dialog, not a graph. */
    private static void stationBindings() throws Exception {
        var fields = new TreeMap<String, String>();
        fields.put("kind", "SceneInteraction");
        fields.put("config", "Shop/Sanctuary/Alchemy Shrine");
        fields.put("source-key", "41");
        fields.put("handler-index", "0");
        fields.put("interaction-action", "Interact");
        fields.put("interaction-expansion", "0");
        fields.put("town-kind", "OpenCatalogCrafter");
        fields.put("station-group", "NORMAL");
        fields.put("station-recipes", "Armor/Snarbolax Coat,Helm/Snarbolax Cap,Armor/Almirian Crusader Armor");
        fields.put("radius", ".49");
        fields.put("shape", "Circle");
        fields.put("x", "3");
        fields.put("y", "8.5");
        fields.put("rotation", "0");
        var spec = new SceneContent.Spec(fields);
        var station = org.tortodrone.core.town.TownCatalog.sceneStation(spec);
        check(station != null, "a native prop station resolves to a station");
        check(
                station.actor().equals("Shop/Sanctuary/Alchemy Shrine")
                        && station.kind().equals("OpenCatalogCrafter")
                        && station.recipes()
                                .equals(List.of(
                                        "Armor/Snarbolax Coat", "Helm/Snarbolax Cap", "Armor/Almirian Crusader Armor")),
                "the station keeps the native catalogue order the client indexes");
        check(
                station.name().equals("~") && station.title().equals("~"),
                "an unlocalised station uses the native no-text sentinel");
        check(
                org.tortodrone.core.town.TownCatalog.sceneStation(new SceneContent.Spec(Map.of(
                                "town-kind", "OpenShop",
                                "config", "Shop/Test")))
                        == null,
                "a shop prop is not served without a prepared catalogue row");

        var properties = new Properties();
        properties.setProperty("format", "1");
        properties.setProperty("layout-sha256", "fixture");
        properties.setProperty("entries", "0");
        fields.forEach((k, v) -> properties.setProperty("entry.0." + k, v));
        var loaded = SceneContent.load(properties, "fixture");
        check(
                loaded.entries().size() == 1
                        && loaded.entries()
                                .getFirst()
                                .spec()
                                .text("town-kind", "")
                                .equals("OpenCatalogCrafter"),
                "the prepared format keeps a station entry and its catalogue");
        for (var refusal : List.of(
                Map.of("interaction-graph", "{\"kind\":\"conversation\",\"id\":\"x\"}"),
                Map.of("town-kind", "OpenWorkshop"),
                Map.of("station-recipes", "Armor/One,Armor/One"))) {
            var broken = new Properties();
            broken.putAll(properties);
            refusal.forEach((k, v) -> broken.setProperty("entry.0." + k, v));
            boolean refused = false;
            try {
                SceneContent.load(broken, "fixture");
            } catch (java.io.IOException expected) {
                refused = true;
            }
            check(refused, "an invalid prop station is refused: " + refusal);
        }
    }

    /** The prepared format refuses an incomplete or non-executable interaction point. */
    private static void loaderRefusals() throws Exception {
        for (var refusal : List.of(
                Map.of(
                        "interaction-action",
                        "Interact",
                        "radius",
                        ".49",
                        "interaction-graph",
                        "{\"kind\":\"conversation\",\"id\":\"@conversation/Fixture Codex\",\"activator\":true}"),
                Map.of(
                        "interaction-action",
                        "Unlock",
                        "radius",
                        ".49",
                        "interaction-graph",
                        "{\"kind\":\"conversation\",\"id\":\"@conversation/Fixture Codex\",\"activator\":true}"),
                Map.of("interaction-action", "Interact", "radius", ".49"))) {
            var properties = new Properties();
            properties.setProperty("format", "1");
            properties.setProperty("layout-sha256", "fixture");
            properties.setProperty("entries", "0");
            properties.setProperty("entry.0.kind", "SceneInteraction");
            properties.setProperty("entry.0.config", "Dynamic/Recon Module/Monstrous Codex");
            properties.setProperty("entry.0.source-key", "3977");
            properties.setProperty("entry.0.handler-index", "0");
            properties.setProperty("entry.0.x", "5");
            properties.setProperty("entry.0.y", "0");
            properties.setProperty("entry.0.rotation", "0");
            refusal.forEach(properties::setProperty);
            boolean refused = false;
            try {
                SceneContent.load(properties, "fixture");
            } catch (java.io.IOException expected) {
                refused = true;
            }
            check(refused, "an incomplete or unwireable interaction point is refused: " + refusal.keySet());
        }
    }

    /** The same prop with the native ForceClientAction prompt instead of a server-side graph. */
    private static SceneContent.Entry forced(String key, float x, float y, String command) {
        var fields = new TreeMap<String, String>();
        fields.put("kind", "SceneInteraction");
        fields.put("config", "Dynamic/Gates/Control Panel (Mission)");
        fields.put("source-key", key);
        fields.put("handler-index", "0");
        fields.put("interaction-action", "Interact");
        fields.put("interaction-expansion", "0");
        fields.put("interaction-command", command);
        fields.put("radius", ".49");
        fields.put("shape", "Circle");
        fields.put("x", Float.toString(x));
        fields.put("y", Float.toString(y));
        fields.put("rotation", "0");
        return new SceneContent.Entry(key, x, y, 0, new SceneContent.Spec(fields));
    }

    private static SceneContent.Entry interaction(String key, float x, float y, String graph) {
        var fields = new TreeMap<String, String>();
        fields.put("kind", "SceneInteraction");
        fields.put("config", "Dynamic/Recon Module/Monstrous Codex");
        fields.put("source-key", key);
        fields.put("handler-index", "0");
        fields.put("interaction-action", "Interact");
        fields.put("interaction-expansion", "0");
        fields.put("interaction-graph", graph);
        fields.put("radius", ".49");
        fields.put("shape", "Circle");
        fields.put("x", Float.toString(x));
        fields.put("y", Float.toString(y));
        fields.put("rotation", "0");
        return new SceneContent.Entry(key, x, y, 0, new SceneContent.Spec(fields));
    }

    private static Map<String, SceneConversation> conversations() {
        var nodes = new LinkedHashMap<String, SceneConversation.Node>();
        nodes.put(
                "part 1a",
                new SceneConversation.Node(
                        "part 1a",
                        "m.monster_codex_battlepod",
                        List.of(new SceneConversation.Response("r.monster_codex", "")),
                        null,
                        null));
        return Map.of(
                "@conversation/Fixture Codex",
                new SceneConversation(
                        "@conversation/Fixture Codex",
                        "n.monster_codex_battlepod",
                        "conversation",
                        "part 1a",
                        null,
                        nodes));
    }
}
