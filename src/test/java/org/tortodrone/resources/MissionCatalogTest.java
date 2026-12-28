package org.tortodrone.resources;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.*;
import java.util.*;
import org.tortodrone.core.mission.MissionCatalog;

/** The complete imported stock mission catalogue and its validation boundaries. */
public final class MissionCatalogTest {
    private MissionCatalogTest() {}

    public static void main(String[] args) throws Exception {
        var baseline = ContentManager.load(Path.of("."));
        var missions = baseline.missions();
        check(missions.size() == 273, "all stock missions are imported");
        check(
                missions.missions("rank").size() == 108
                        && missions.missions("prestige").size() == 147
                        && missions.missions("expansion").size() == 3
                        && missions.missions("hidden").size() == 15,
                "stock implementation split is retained");
        check(
                missions.groups().size() == 1
                        && missions.group("operation_crimson_hammer").purchase()
                        && missions.group("operation_crimson_hammer").name().equals("Operation Crimson Hammer"),
                "Crimson Hammer group is imported with purchase access");
        check(
                missions.properties().size() == 27
                        && missions.property("Rank/Rank 1").prestigeAvg() == 10
                        && missions.property("Rank/Rank 10").prestigeMax() == 200,
                "prestige/crown properties are retained");

        var comlinks = baseline.comlinks();
        check(comlinks.size() == 35, "every rank conversation mission has comlink dialogue");
        var shoppingAgain = comlinks.get("shopping_again");
        check(
                shoppingAgain != null
                        && shoppingAgain.name().equals("Mission/Rank/Lets Go Shopping Again A")
                        && shoppingAgain.initial().equals("part 1a")
                        && shoppingAgain.nodes().size() == 2
                        && shoppingAgain
                                .nodes()
                                .get("part 1a")
                                .responses()
                                .getFirst()
                                .destination()
                                .equals("part 2a")
                        && shoppingAgain
                                .nodes()
                                .get("part 2a")
                                .responses()
                                .getFirst()
                                .terminal(),
                "the armorsmith card dialogue keeps its two-screen stock chain");
        var trace = comlinks.get("another_trace");
        check(
                trace != null
                        && trace.initial().equals("node_1")
                        && trace.nodes().size() == 4
                        && trace.nodes()
                                .get("node_1")
                                .responses()
                                .getFirst()
                                .destination()
                                .equals("node_2")
                        && trace.nodes().get("node_end").responses().getFirst().terminal(),
                "derived Simple Images dialogue keeps its chain and terminal screen");
        var shadow = comlinks.get("shadow_knows");
        check(
                shadow != null
                        && shadow.nodes().size() == 6
                        && !shadow.nodes().get("part 4a").responses().getFirst().terminal()
                        && shadow.nodes()
                                .get("part 4a")
                                .responses()
                                .get(1)
                                .destination()
                                .equals("part 5a")
                        && shadow.nodes().get("part 6a").responses().getFirst().terminal(),
                "original dialogue keeps decline branches apart from the closing response");
        check(
                comlinks.get("a_call_to_arms").initial().equals("node_end"),
                "a one-message comlink starts on its closing screen");

        var reporting = comlinks.get("reporting_duty");
        check(
                reporting != null
                        && reporting.name().equals("Mission/Rank/Reporting for Duty B")
                        && reporting.initial().equals("node_1")
                        && reporting.nodes().size() == 5
                        && reporting
                                .nodes()
                                .get("node_4")
                                .responses()
                                .getFirst()
                                .destination()
                                .equals("node_end")
                        && reporting
                                .nodes()
                                .get("node_end")
                                .responses()
                                .getFirst()
                                .terminal(),
                "the reporting-for-duty NPC conversation is delivered from the mission card");
        var alchemyBeginners = comlinks.get("alchemy_beginners");
        check(
                alchemyBeginners != null
                        && alchemyBeginners.initial().equals("part 1a")
                        && alchemyBeginners.nodes().size() == 11
                        && alchemyBeginners
                                .nodes()
                                .get("part 9a")
                                .responses()
                                .getFirst()
                                .destination()
                                .equals("part 10a")
                        && alchemyBeginners
                                .nodes()
                                .get("part 9a")
                                .responses()
                                .get(1)
                                .destination()
                                .equals("part 10b")
                        && alchemyBeginners
                                .nodes()
                                .get("part 10a")
                                .responses()
                                .getFirst()
                                .destination()
                                .equals("part 10b")
                        && alchemyBeginners
                                .nodes()
                                .get("part 10b")
                                .responses()
                                .getFirst()
                                .terminal(),
                "the alchemy tutorial keeps its two-choice branch and single closing screen");
        check(
                comlinks.get("minerals_rock").nodes().size() == 6
                        && comlinks.get("minerals_rock")
                                .nodes()
                                .get("part 2a")
                                .userInterface()
                                .arguments()
                                .get("image")
                                .equals("ui/conversation/images/gate_construction/step1_minerals.png")
                        && comlinks.get("alchemy_mastery").nodes().size() == 4
                        && comlinks.get("advanced_alchemy").nodes().size() == 3,
                "the mineral and later alchemy conversations keep their stock screens");

        var chasm = missions.mission("crossing_chasm");
        check(
                chasm.name().equals("Rank/01/1.2/Crossing the Chasm")
                        && chasm.rank() == 1
                        && chasm.subrank() == 2
                        && !chasm.repeatable()
                        && chasm.rescueCamp()
                        && chasm.test().equals("old_experience"),
                "rank pair and rescue test fields match the stock card");
        for (var opening : org.tortodrone.core.character.OpeningMission.values())
            check(
                    !missions.grants(opening.id()).isEmpty(),
                    "opening mission rewards come from concrete content grants: " + opening.id());
        check(
                chasm.gate()
                        && chasm.rewards().size() == 1
                        && chasm.rewards().getFirst().config().equals("Mission/Rank/01/1.2/Crossing the Chasm (Easy)")
                        && chasm.rewards().getFirst().difficulty().equals("EASY"),
                "gate reward reference is retained verbatim");

        var alchemy = missions.mission("alchemy_beginners");
        check(
                alchemy.conversation()
                        && alchemy.requirement().model().equals("character/npc/crew/model_bosco.dat")
                        && alchemy.requirement().conversation().equals("Mission/Rank/Alchemy for Beginners A")
                        && alchemy.needMission().equals("mission_sprite_3"),
                "conversation mission keeps its NPC, conversation and prerequisite");
        check(alchemy.requirement().modelArguments().isEmpty(), "absent native model arguments stay absent");

        var prestige = missions.mission("p_anniversary_shock_r4");
        check(
                prestige.rewards().size() == 3
                        && prestige.rewards().get(1).difficulty().equals("MEDIUM")
                        && prestige.rewards().get(2).difficulty().equals("HARD"),
                "prestige difficulty rewards are retained");
        var compound = prestige.rewards().getFirst().arguments().get("Entries");
        check(
                compound instanceof Map<?, ?> entries
                        && entries.get("entries") instanceof List<?> list
                        && list.size() == 2,
                "compound spawn-table reward arguments are retained as native data");
        check(
                prestige.restrictions().stream()
                                .anyMatch(r ->
                                        r.type().equals("event") && r.event().equals("Anniversary"))
                        && prestige.restrictions().stream()
                                .anyMatch(r -> r.type().equals("rank_range") && r.rank() == 4 && r.maxRank() == 6),
                "event and rank restrictions are retained");

        var expansion = missions.mission("operation_crimson_hammer_1");
        check(
                expansion.type().equals("expansion")
                        && expansion.group().equals("operation_crimson_hammer")
                        && expansion.prestige().equals("MAX")
                        && expansion.rewards().getFirst().config().contains("Easy"),
                "expansion card keeps its group and reward");
        check(
                !missions.mission("lab_1").missionProps().isEmpty()
                        && !missions.mission("lab_1").restrictions().isEmpty()
                        && missions.mission("lab_1").requirement().hasObjective() == false,
                "hidden laboratory card keeps its restriction and objective");

        check(
                missions.rankBoard(2, 2).stream()
                        .map(MissionCatalog.Entry::id)
                        .toList()
                        .equals(List.of(
                                "mission_sprite_1",
                                "skies_under_cradle",
                                "mission_sprite_2",
                                "scarlet_fortress",
                                "mission_sprite_3",
                                "monstrous_research",
                                "alchemy_beginners",
                                "time_to_crafty")),
                "rank board uses descending priority and a stable tie break");
        check(
                missions.availableRankCards(2, 2, Set.of("mission_sprite_1", "mission_sprite_2")).stream()
                        .map(MissionCatalog.Entry::id)
                        .noneMatch(Set.of("mission_sprite_1", "mission_sprite_2")::contains),
                "completed cards leave the board");
        check(
                missions.availableRankCards(2, 2, Set.of()).stream()
                        .map(MissionCatalog.Entry::id)
                        .noneMatch("alchemy_beginners"::equals),
                "an unmet needMission prerequisite withholds its card");

        // Completed rank cards stay startable only under the stock replay rule. Rewards and
        // prestige still pay once, so replay eligibility is separate from settlement.
        var replayRank = new org.tortodrone.core.character.KnightProgress(3, 2, 0);
        check(
                missions.eligible("shadow_beast", replayRank, Set.of())
                        && missions.eligible("shadow_beast", replayRank, Set.of("shadow_beast")),
                "a completed repeatable rank mission starts again");
        check(
                !missions.eligible(
                        "choose_your_sprite",
                        new org.tortodrone.core.character.KnightProgress(2, 3, 0),
                        Set.of("mission_sprite_3", "choose_your_sprite")),
                "a completed non-repeatable rank mission stays closed");
        check(
                !missions.eligible(
                        "monstrous_research",
                        new org.tortodrone.core.character.KnightProgress(2, 2, 0),
                        Set.of("monstrous_research")),
                "a completed rank exchange is not replayable");
        // The opening checkpoint pins only a first attempt. Once completed, the stock replay
        // rule alone decides, so a Haven knight can reopen an earlier conversation card.
        var campRank = new org.tortodrone.core.character.KnightProgress(3, 2, 0, 2);
        var havenRank = new org.tortodrone.core.character.KnightProgress(3, 2, 0, 3);
        check(
                !missions.eligible("first_contact_b", campRank, Set.of())
                        && missions.eligible("first_contact_b", campRank, Set.of("ancient_generator"))
                        && missions.eligible("first_contact_b", havenRank, Set.of("ancient_generator"))
                        && missions.eligible("first_contact_b", havenRank, Set.of("first_contact_b")),
                "an uncompleted opening card needs its prerequisite, while a completed early card replays from Haven");
        check(
                !missions.eligible("crossing_chasm_b", havenRank, Set.of())
                        && missions.eligible("crossing_chasm_b", havenRank, Set.of("first_contact_b")),
                "Crossing the Chasm stays gated by its prerequisite at the Haven checkpoint");
        var freshStage = new org.tortodrone.core.character.KnightProgress(2, 1, 0, 3);
        check(
                missions.eligible("welcome_to_haven", freshStage, Set.of())
                        && missions.eligible("securing_camp", freshStage, Set.of())
                        && !missions.eligible(
                                "securing_camp",
                                new org.tortodrone.core.character.KnightProgress(1, 1, 0, 0),
                                Set.of()),
                "fresh Crash Site completion can reach Welcome and the Rescue Camp chain, while tutorial-incomplete knights cannot skip into it");
        // Promotion follows the client's visible-card branch (Rank.d). The retired 2.1 card
        // cannot keep the pair open once every deployed card there is complete.
        var done21 = new TreeSet<>(List.of("laboratory_visit", "pumping_up", "reporting_duty", "welcome_to_haven"));
        check(
                Arrays.equals(
                                missions.promotionFor(
                                        new org.tortodrone.core.character.KnightProgress(2, 1, 0), done21),
                                new int[] {2, 2})
                        && !done21.contains("go_shopping"),
                "a retired card does not hold the 2.1 rank pair open");

        // Every rank pair, not only 2.2: board order and prerequisite gating stay uniform.
        var pairs = new TreeSet<String>();
        for (var card : missions.missions("rank")) {
            check(
                    card.rank() >= 1 && card.rank() <= 10 && card.subrank() >= 1 && card.subrank() <= 4,
                    "rank pair within the stock range: " + card.id());
            pairs.add(card.rank() + "." + card.subrank());
        }
        check(pairs.size() == 27, "the catalogue covers 27 occupied rank subranks: " + pairs);
        check(
                pairs.contains("1.1") && pairs.contains("9.4") && pairs.contains("10.2"),
                "early, late and prestige levels are all represented");
        for (var pair : pairs) {
            int rank = Integer.parseInt(pair.substring(0, pair.indexOf('.')));
            int subrank = Integer.parseInt(pair.substring(pair.indexOf('.') + 1));
            var board = missions.rankBoard(rank, subrank);
            check(!board.isEmpty(), "board is never empty for an occupied pair: " + pair);
            var sorted = new ArrayList<>(board);
            sorted.sort(Comparator.comparingInt(MissionCatalog.Entry::priority)
                    .reversed()
                    .thenComparing(MissionCatalog.Entry::id));
            check(board.equals(sorted), "board order is priority descending then id: " + pair);
            var available = missions.availableRankCards(rank, subrank, Set.of());
            for (var card : board)
                check(
                        available.contains(card) == card.needMission().isEmpty(),
                        "only unmet prerequisites withhold " + card.id());
        }
        // The longest stock chain releases one card at a time.
        var chain = new LinkedHashSet<String>();
        for (String expected : List.of(
                "the_flickering_flame", "shadowplay", "a_call_to_arms", "dreams_and_nightmares", "delved_too_deep")) {
            check(
                    missions.availableRankCards(10, 2, chain).stream()
                            .map(MissionCatalog.Entry::id)
                            .toList()
                            .equals(List.of(expected)),
                    "rank 10.2 chain releases " + expected);
            chain.add(expected);
        }
        check(missions.availableRankCards(10, 2, chain).isEmpty(), "a completed chain leaves no card");
        for (int rank = 1; rank <= 10; rank++) {
            var property = missions.property("Rank/Rank " + rank);
            check(
                    property != null
                            && property.prestigeLow() <= property.prestigeAvg()
                            && property.prestigeAvg() <= property.prestigeHigh()
                            && property.prestigeHigh() <= property.prestigeMax(),
                    "prestige ranges stay ordered: rank " + rank);
        }

        Path dir = Files.createTempDirectory("tortodrone-mission-test-");
        try {
            write(dir, "missions/first/mission.yml", """
                missions:
                  first:
                    name: Rank/01/1.1/First
                    type: rank
                    rank: 1
                    subrank: 1
                    needMission: second
                """);
            write(dir, "missions/second/mission.yml", """
                missions:
                  second:
                    name: Rank/01/1.1/Second
                    type: rank
                    deployment: PRODUCTION
                    rank: 1
                    subrank: 1
                    repeatable: true
                    rescueCamp: true
                """);
            var small = MissionYaml.definitions(dir).missions();
            check(
                    small.size() == 2
                            && small.availableRankCards(1, 1, Set.of()).stream()
                                    .map(MissionCatalog.Entry::id)
                                    .toList()
                                    .equals(List.of("second"))
                            && small.availableRankCards(1, 1, Set.of("second")).stream()
                                    .map(MissionCatalog.Entry::id)
                                    .toList()
                                    .equals(List.of("first")),
                    "needMission gates cards until its prerequisite is complete");
            check(
                    !small.eligible(
                                    "second",
                                    new org.tortodrone.core.character.KnightProgress(1, 1, 0, 2),
                                    Set.of("second"))
                            && small.eligible(
                                    "second",
                                    new org.tortodrone.core.character.KnightProgress(1, 1, 0, 3),
                                    Set.of("second")),
                    "a completed rescue-camp card replays only after Haven access");
            check(
                    MissionYaml.definitions(dir.resolve("absent")).missions().size() == 0,
                    "a deployment without missions keeps an empty catalogue");
            write(dir, "shared/missions/properties.yml", """
                properties:
                  Rank/Rank 1:
                    name: Rank/Rank 1
                    prestigeLow: 5
                    prestigeAvg: 4
                    prestigeHigh: 15
                    prestigeMax: 20
                """);
            fails(() -> MissionYaml.definitions(dir), "Invalid mission property range");
            Files.delete(dir.resolve("shared/missions/properties.yml"));
            write(dir, "missions/broken/mission.yml", """
                missions:
                  broken:
                    name: Rank/01/1.1/Third
                    type: rank
                    rank: 1
                    subrank: 1
                    needMission: missing
                """);
            fails(() -> MissionYaml.definitions(dir), "missing mission");
            write(dir, "missions/broken/mission.yml", """
                missions:
                  broken:
                    name: Rank/01/1.1/Third
                    type: rank
                    rank: 11
                    subrank: 1
                """);
            fails(() -> MissionYaml.definitions(dir), "invalid rank pair");
            write(dir, "missions/broken/mission.yml", """
                missions:
                  broken:
                    name: Rank/01/1.1/Third
                    type: rank
                    rank: 1
                    subrank: 1
                    invented: true
                """);
            fails(() -> MissionYaml.definitions(dir), "unknown field");
            write(dir, "missions/broken/mission.yml", """
                missions:
                  broken:
                    name: Rank/01/1.1/Third
                    type: prestige
                    restrictions:
                      - type: schedule
                        schedule:
                          refTime: 1
                          interval: every day
                """);
            fails(() -> MissionYaml.definitions(dir), "invalid schedule interval");
        } finally {
            delete(dir);
        }
        System.out.println(
                "PASS: 273 stock missions, groups, properties, board ordering, prerequisites, replay rules and bounded rejection");
    }

    private static void write(Path dir, String name, String text) throws Exception {
        Path file = dir.resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    private static void fails(Action action, String message) throws Exception {
        try {
            action.run();
            throw new AssertionError("Invalid mission catalogue accepted: " + message);
        } catch (java.io.IOException expected) {
            check(
                    expected.getMessage() != null
                            && expected.getMessage()
                                    .toLowerCase(Locale.ROOT)
                                    .contains(message.toLowerCase(Locale.ROOT)),
                    "actionable error: " + expected);
        }
    }

    private static void delete(Path root) throws Exception {
        try (var paths = Files.walk(root)) {
            for (Path p : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
        }
    }

    private interface Action {
        void run() throws Exception;
    }
}
