package org.tortodrone.resources;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.*;
import java.util.*;
import org.tortodrone.core.mission.MissionCatalog;
import org.tortodrone.core.world.SceneConversation;

/** Every card the stock client draws has complete dialogue, grants and route logic. */
public final class MissionCoverageTest {
    private MissionCoverageTest() {}

    public static void main(String[] args) throws Exception {
        var content = ContentManager.load(Path.of("."));
        var missions = content.missions();
        var comlinks = content.comlinks();
        var gates = content.gates();
        Path dir = Path.of("content/missions");

        var drawn = missions.missions("rank").stream()
                .filter(MissionCatalog::drawnByClient)
                .toList();
        check(drawn.size() == 96, "the client draws 96 rank cards: " + drawn.size());

        // Dialogue coverage: every drawn conversation card opens a comlink, except the one
        // scene-bound briefing, and the two lobby gate conversations still need their flow.
        var conversations = drawn.stream()
                .filter(MissionCatalog.Entry::conversation)
                .map(MissionCatalog.Entry::id)
                .collect(java.util.stream.Collectors.toCollection(TreeSet::new));
        var gateConversations = drawn.stream()
                .filter(e -> e.requirement().type().equals("gate_conversation"))
                .map(MissionCatalog.Entry::id)
                .collect(java.util.stream.Collectors.toCollection(TreeSet::new));
        var missing = new TreeSet<String>();
        for (var id : conversations) if (!gateConversations.contains(id) && !comlinks.contains(id)) missing.add(id);
        check(
                conversations.size() == 34 && missing.equals(Set.of("securing_camp")),
                "every drawn conversation card has a comlink except the scene-bound briefing: " + missing);
        check(
                gateConversations.equals(Set.of("choose_your_sprite", "laboratory_visit")),
                "the only drawn lobby gate conversations are the two known cards: " + gateConversations);
        // The Spiral Laboratory gate names no conversation, so its archived Laboratory Visit B
        // graph is served as the arrival briefing; choose_your_sprite stays unimplemented.
        check(
                comlinks.contains("laboratory_visit") && !comlinks.contains("choose_your_sprite"),
                "only the sprite-mission gate conversation stays without a comlink");
        check(comlinks.size() == 35, "the catalogue carries 35 comlink graphs: " + comlinks.size());

        // The five NPC substitutes take their graph from the "B" conversation; everything else
        // must serve exactly the conversation its mission requirement names.
        var stockNpc =
                Set.of("reporting_duty", "minerals_rock", "alchemy_beginners", "alchemy_mastery", "advanced_alchemy");
        for (var id : comlinks.conversations().keySet()) {
            var mission = missions.mission(id);
            var graph = comlinks.get(id);
            check(
                    mission != null
                            && (mission.requirement().type().equals("conversation")
                                    || mission.requirement().type().equals("gate_conversation")),
                    "every comlink belongs to a conversation mission: " + id);
            String required = mission.requirement().conversation();
            check(
                    graph.initial() != null && graph.nodes().containsKey(graph.initial()),
                    "comlink starts on a real node: " + id);
            if (id.equals("laboratory_visit")) {
                check(
                        required.isEmpty() && graph.name().equals("n.biotech_chief"),
                        "stock gate conversation names no graph; the archived visit briefing speaks as Morlin");
            } else if (stockNpc.contains(id)) {
                check(
                        required.endsWith(" A")
                                && graph.name().equals(required.substring(0, required.length() - 2) + " B"),
                        "NPC substitute serves the matching B dialogue: " + id);
            } else {
                check(graph.name().equals(required), "comlink serves its required conversation: " + id);
            }
            if (!mission.requirement().model().isEmpty())
                check(
                        graph.model() != null
                                && graph.model()
                                        .name()
                                        .equals(mission.requirement().model()),
                        "comlink keeps the mission NPC model: " + id);
        }

        // Graph shape: one settling close, no dangling jumps, every screen reachable and every
        // screen able to reach the settling close. A response without a destination declines the
        // mission and closes without settling; stock uses that in exactly four dialogues.
        var declines = new TreeSet<String>();
        for (var id : comlinks.conversations().keySet()) declines.addAll(declineNodes(id, comlinks.get(id)));
        check(
                declines.equals(Set.of(
                        "elemental_my_dear/part 3a",
                        "pierce_of_cake/part 4a",
                        "shadow_knows/part 4a",
                        "welcome_to_haven/part 5a")),
                "only the stock decline branches close without settling: " + declines);

        // Rewards and prestige: a drawn card never offers a reward or property band that the
        // server cannot resolve. `new_threat` is the stock card with no reward list at all.
        var noRewards = new TreeSet<String>();
        for (var card : drawn) {
            if (card.rewards().isEmpty()) noRewards.add(card.id());
            else check(!missions.grants(card.id()).isEmpty(), "drawn reward card has concrete grants: " + card.id());
            check(
                    card.missionProps().isEmpty() || missions.property(card.missionProps()) != null,
                    "drawn card resolves its prestige property: " + card.id());
        }
        check(noRewards.equals(Set.of("new_threat")), "only the stock reward-less card stays empty: " + noRewards);

        // Routes: every drawable gate card carries its imported route summary. Rank 7-8 rotating
        // wheels are advertised from their official capture while their scenes stay unbundled.
        for (var card : drawn) {
            if (!card.gate()) continue;
            check(
                    Files.isRegularFile(dir.resolve(card.id()).resolve("route.yml")),
                    "every drawn gate card has a route summary: " + card.id());
            check(gates.gate(card.id()) != null, "route file is registered as a gate: " + card.id());
        }
        check(gates.gates().size() == 167, "the stock capture carries 167 mission gate summaries");
        for (var gate : gates.gates()) {
            var mission = missions.mission(gate.missionId());
            check(
                    mission != null
                            && (mission.gate() || mission.requirement().type().equals("conversation"))
                            && Files.isRegularFile(dir.resolve(gate.missionId()).resolve("route.yml")),
                    "every mission gate comes from a gate or conversation mission route file: " + gate.missionId());
        }
        var genericIds = new TreeSet<Integer>();
        var rotatingIds = new TreeSet<Integer>();
        for (var gate : gates.sharedGates()) {
            check(
                    gate.ownerKnightId() == 0 && gate.gateId() != 397,
                    "shared gates carry no tutorial or player-owned gate: " + gate.gateId());
            if (gate.kind() == org.tortodrone.core.mission.MissionGates.Kind.GENERIC) genericIds.add(gate.gateId());
            else {
                rotatingIds.add(gate.gateId());
                check(
                        gate.themes().size() == 6
                                && gate.wheels().stream()
                                        .anyMatch(w ->
                                                w.kind() == org.tortodrone.core.mission.MissionGates.WheelKind.RANDOM),
                        "shared rotating gate keeps six themes and its Random wheels: " + gate.gateId());
            }
        }
        check(
                genericIds.equals(Set.of(
                                104, 201, 202, 211, 212, 213, 214, 587, 1916, 3094, 3306, 3307, 3308, 3313, 3314, 3315))
                        && rotatingIds.equals(Set.of(3312, 3316, 3317, 3318, 3319, 3320, 3321)),
                "shared generic and rotating gate ids match the stock capture: " + genericIds + " " + rotatingIds);
        check(
                gates.sharedGate(295) == null
                        && gates.sharedGate(3312) != null
                        && gates.gates().stream()
                                .anyMatch(g -> g.gateId() == 567 && "p_halloween_r3".equals(g.prestigeId())),
                "mission gates keep their gate ids and prestige requirements");

        System.out.println("PASS: " + drawn.size() + " drawn cards, " + comlinks.size() + " comlinks, "
                + gates.gates().size() + " mission gates, "
                + gates.sharedGates().size()
                + " shared gates; dialogue, grants and route coverage complete");
    }

    /** Validate one graph and return the screens whose response closes without settling. */
    private static Set<String> declineNodes(String id, SceneConversation graph) {
        var nodes = graph.nodes();
        var declines = new TreeSet<String>();
        String terminalNode = null;
        int terminalResponses = 0;
        for (var entry : nodes.entrySet()) {
            for (var response : entry.getValue().responses()) {
                String destination = response.destination();
                if (response.terminal()) {
                    terminalResponses++;
                    check(terminalNode == null, "comlink has a single closing screen: " + id);
                    terminalNode = entry.getKey();
                    check(
                            destination == null || destination.isEmpty(),
                            "closing response has no destination: " + id + "/" + entry.getKey());
                } else if (destination != null && !destination.isEmpty()) {
                    check(
                            nodes.containsKey(destination),
                            "response jumps to a real node: " + id + "/" + entry.getKey());
                } else {
                    declines.add(id + "/" + entry.getKey());
                }
            }
        }
        check(
                terminalResponses == 1,
                "comlink has exactly one closing response: " + id + " (" + terminalResponses + ")");

        var seen = new HashSet<String>();
        var todo = new ArrayDeque<String>();
        todo.add(graph.initial());
        seen.add(graph.initial());
        while (!todo.isEmpty()) {
            for (var response : nodes.get(todo.remove()).responses()) {
                String destination = response.destination();
                if (destination == null || destination.isEmpty()) continue;
                check(nodes.containsKey(destination), "reachable jump exists: " + id + " -> " + destination);
                if (seen.add(destination)) todo.add(destination);
            }
        }
        check(
                seen.equals(nodes.keySet()),
                "every comlink node is reachable: " + id + " (" + seen.size() + "/" + nodes.size() + ")");

        for (var start : nodes.keySet()) {
            var reached = new HashSet<String>();
            var stack = new ArrayDeque<String>();
            stack.add(start);
            reached.add(start);
            while (!stack.isEmpty()) {
                for (var response : nodes.get(stack.remove()).responses()) {
                    String destination = response.destination();
                    if (destination != null && !destination.isEmpty() && reached.add(destination))
                        stack.add(destination);
                }
            }
            check(
                    terminalNode != null && reached.contains(terminalNode),
                    "every comlink screen can reach the settling close: " + id + "/" + start);
        }
        return declines;
    }
}
