package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.*;
import java.util.Comparator;
import org.tortodrone.core.character.OpeningMission;
import org.tortodrone.core.mission.MissionRun;
import org.tortodrone.core.mission.OpeningGate;
import org.tortodrone.resources.ContentManager;

/** Shipped content advertises the pinned opening gate only when its original floor,
 * destination and generator controls are all present. */
public final class OpeningGateContentTest {
    private OpeningGateContentTest() {}

    public static void main(String[] args) throws Exception {
        var content = ContentManager.load(Path.of("."));
        var registry = org.tortodrone.world.SceneRegistry.create(content);
        var gate = registry.openingGate(OpeningMission.ANCIENT_GENERATOR);
        check(gate != null, "shipped content carries the verified Ancient Generator gate");
        check(
                gate.source().id() == OpeningGate.GENERATOR_SCENE
                        && gate.destination().id() == 218,
                "the gate keeps its original floor and powered Camp destination");
        check(
                gate.entrance().id() == 82 && gate.arrival().id() == 5158,
                "the authored Generator entrance and Camp arrival are retained");
        check(
                gate.destination().town()
                        && gate.destination().spawnX() == 9.5f
                        && gate.destination().spawnY() == 2.5f,
                "the Camp arrival remains walkable at the authored point");
        var routes = registry.gates();
        var generator = routes.gate("ancient_generator");
        check(
                generator != null
                        && generator.gateId() == 398
                        && generator
                                .colors()
                                .equals(java.util.List.of(
                                        new org.tortodrone.core.mission.MissionGates.Colorization.Normal(532),
                                        new org.tortodrone.core.mission.MissionGates.Colorization.Normal(787)))
                        && generator.wheels().size() == 2
                        && generator.wheels().getFirst().start() == 1798416000000L
                        && generator.wheels().stream()
                                .allMatch(w ->
                                        w.wedges().getFirst().colorizations().size() == 2),
                "the live Generator gate route keeps its latest colors, wedge colors and start");
        check(routes.gates().size() == 167, "the kit imports every stock mission gate summary");
        var shadow = routes.gate("shadow_beast");
        check(shadow != null, "the live Shadow Beast gate is imported");
        check(
                shadow.wheels().getFirst().wedges().getFirst().colorizations().size() == 2
                        && shadow.wheels()
                                        .get(1)
                                        .wedges()
                                        .getFirst()
                                        .colorizations()
                                        .getFirst()
                                instanceof org.tortodrone.core.mission.MissionGates.Colorization.CustomOffsets,
                "Shadow Beast keeps Normal and CustomOffsets wedge colorizations");
        var run = registry.missionRoute("shadow_beast", 1, 1, "MEDIUM");
        check(run != null && run.lastFloor() == false, "Shadow Beast route is playable and starts on its lobby");
        check(
                run.floors().stream().map(f -> f.scene().id()).toList().equals(java.util.List.of(351, 380, 382, 384)),
                "Shadow Beast keeps the live floor order");
        check(
                run.floors().stream()
                        .map(MissionRun.Floor::exit)
                        .toList()
                        .equals(java.util.List.of("524", "4661", "5638", "537")),
                "each floor keeps its authored completing elevator");
        var second = run.advance();
        check(
                !run.lastFloor()
                        && second.floor() == 1
                        && second.source().id() == 380
                        && second.exitKey().equals("4661")
                        && second.destination() == run.destination(),
                "a run advances one authored floor at a time");
        var finalFloor = run.advance().advance().advance();
        check(finalFloor.lastFloor() && finalFloor.source().id() == 384, "the final authored floor is last");
        boolean refused = false;
        try {
            finalFloor.advance();
        } catch (IllegalStateException expected) {
            refused = true;
        }
        check(refused, "the final floor has no successor");
        check(
                registry.availableGates().stream().anyMatch(g -> g.missionId().equals("shadow_beast")),
                "the fully bundled route is advertised");
        check(
                registry.availableGates().stream().noneMatch(g -> g.missionId().equals("ancient_generator")),
                "the pinned opening gate is not advertised twice");
        check(
                registry.missionRoute("choose_your_sprite", 1, 1, "EASY") == null,
                "sprite-mission gate conversations stay unimplemented");
        check(
                registry.missionRoute("hall_of_heroes_4", 1, 1, "EASY") == null,
                "a lone lobby ring is not a playable mission route");
        var advertised = registry.availableGates();
        check(
                advertised.size()
                                == routes.gates().size()
                                        - 1
                                        + routes.sharedGates().size()
                        && advertised.stream()
                                .noneMatch(g -> g.kind() == org.tortodrone.core.mission.MissionGates.Kind.MISSION
                                        && g.missionId().equals("ancient_generator"))
                        && advertised.stream()
                                .allMatch(g -> g.kind() == org.tortodrone.core.mission.MissionGates.Kind.MISSION
                                        ? routes.gate(g.missionId()) != null
                                        : routes.sharedGate(g.gateId()) != null)
                        && advertised.equals(advertised.stream()
                                .sorted(Comparator.comparingInt(org.tortodrone.core.mission.MissionGates.Gate::gateId))
                                .toList()),
                "every mission and shared gate summary except the pinned opening gate stays advertised in gate-id order");
        check(
                registry.sharedGate(397) == null
                        && registry.sharedGate(3312) != null
                        && registry.sharedGate(3312)
                                .themes()
                                .equals(java.util.List.of("FIEND", "FIRE", "UNDEAD", "FREEZE", "UNDEAD", "FIRE"))
                        && registry.sharedGate(3312).wheels().size() == 30
                        && registry.sharedGate(104)
                                        .wheels()
                                        .getFirst()
                                        .wedges()
                                        .getFirst()
                                        .scene()
                                == 294
                        && advertised.stream()
                                .anyMatch(g -> g.gateId() == 201 && g.colors().isEmpty())
                        && advertised.stream()
                                .noneMatch(g -> g.kind() == org.tortodrone.core.mission.MissionGates.Kind.GENERIC
                                        && g.gateId() == 397),
                "shared generic and rotating summaries keep their stock ids, themes, colors and wheels");
        check(
                advertised.stream().anyMatch(g -> g.missionId().equals("choose_your_sprite"))
                        && advertised.stream().anyMatch(g -> g.missionId().equals("hall_of_heroes_4")),
                "unimplemented routes keep their client summary so Start can explain the refusal");
        for (var rotating : java.util.List.of("beyond_axes_of_evil", "return_of_ur", "rotting_metropolis")) {
            var summary = routes.gate(rotating);
            check(
                    summary != null
                            && advertised.contains(summary)
                            && summary.wheels().size() >= 3
                            && summary.wheels().stream().anyMatch(w -> w.wedgeCount() > 1)
                            && registry.missionRoute(rotating, 1, 1, "EASY") == null,
                    "rotating rank summary is advertised with its wheel data and refuses play: " + rotating);
        }
        // Pre-sprite rank cards whose route ends in an authored conversation floor.
        var pump = registry.missionRoute("pumping_up", 1, 1, "EASY");
        check(
                pump != null
                        && pump.floors().size() == 1
                        && pump.source().id() == 28906
                        && pump.current().conversation()
                        && pump.briefing().isEmpty(),
                "Pumping Up completes through its own scene conversation");
        var lab = registry.missionRoute("laboratory_visit", 1, 1, "EASY");
        check(
                lab != null
                        && lab.floors().size() == 1
                        && lab.source().id() == 30893
                        && lab.current().conversation()
                        && lab.briefing().equals("laboratory_visit"),
                "Spiral Laboratory arrives with its visit briefing");
        var chasm = registry.missionRoute("crossing_chasm_b", 1, 1, "EASY");
        check(
                chasm != null
                        && chasm.floors().stream()
                                .map(f -> f.scene().id())
                                .toList()
                                .equals(java.util.List.of(351, 314))
                        && chasm.destination().town(),
                "Crossing the Chasm B trims the trailing Haven wedge and returns home");
        var playable = registry.availableGates().stream()
                .filter(g -> g.kind() == org.tortodrone.core.mission.MissionGates.Kind.MISSION)
                .filter(route -> registry.missionRoute(route.missionId(), 1, 1, "EASY") != null)
                .toList();
        check(
                playable.stream()
                        .noneMatch(g -> routes.gate(g.missionId()).prestigeId() != null
                                || !routes.gate(g.missionId()).missionId().equals(g.missionId())),
                "prestige and non-mission summaries never become playable routes");
        check(
                playable.stream()
                        .map(g -> g.missionId())
                        .toList()
                        .containsAll(java.util.List.of(
                                "shadow_beast", "pumping_up", "laboratory_visit", "crossing_chasm_b")),
                "every fully bundled route stays playable after advertising the remaining imported gates");
        System.out.println(
                "PASS: shipped Ancient Generator floor, generator controls, entrance and Camp arrival satisfy the pinned opening gate");
        System.out.println(
                "PASS: imported mission gates advertise their client summaries while unsupported routes refuse actionably");
    }
}
