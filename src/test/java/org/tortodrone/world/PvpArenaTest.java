package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.Path;
import java.util.*;
import org.tortodrone.core.world.FireCatalog;
import org.tortodrone.core.world.SceneHealth;
import org.tortodrone.resources.ContentManager;

/** The PvP arena is a separate test scene: player damage is accepted there, both spawn pads are
 *  authored, and the elevator portal returns to the combat lab instead of adding random respawns
 *  to another scene. */
public final class PvpArenaTest {
    public static void main(String[] args) throws Exception {
        var catalog = ContentManager.load(Path.of(".")).scenes();
        var arena = catalog.scene(1501);
        var lab = catalog.scene(1500);

        check(arena.id() == 1501 && arena.name().equals("PvP Arena"), "the arena keeps its own scene id");
        check(arena.kind().equals("test") && arena.training(), "the arena runs the shared practice rules");
        check(
                Math.round(arena.content().stats().getOrDefault("player.damage-mask", 0f)) == 15,
                "the arena accepts every player damage flag");
        check(
                Math.round(lab.content().stats().getOrDefault("player.damage-mask", 0f)) == 13,
                "the combat lab keeps the non-PvP player damage mask");
        check(friendlyFire(arena.content()), "a knight attack damages another knight in the arena");
        check(!friendlyFire(lab.content()), "the same attack is refused in the combat lab");

        var pads = arena.content().entries().stream()
                .filter(e -> Arrays.asList(e.spec().text("tags", "").split(",")).contains("pvp-spawn"))
                .toList();
        check(pads.size() == 2, "the arena authors two PvP spawn pads");
        check(
                pads.stream().anyMatch(p -> p.x() < 0) && pads.stream().anyMatch(p -> p.x() > 0),
                "the spawn pads sit on opposite sides");
        check(pads.stream().allMatch(p -> arena.collision().walkable(p.x(), p.y())), "both spawn pads are walkable");
        check(
                pads.stream().allMatch(p -> p.spec().integer("delay", 0) == 5000),
                "both spawn pads use the stock five-second cadence");
        check(
                pads.stream()
                        .allMatch(p -> "Pickup/Vial/Fire Vial".equals(p.spec().text("child.pickup-item", ""))),
                "both spawn pads respawn the stock base Fire Vial");
        var vial = arena.content().items().get("Pickup/Vial/Fire Vial");
        check(
                vial != null
                        && vial.text("kind", "").equals("vial")
                        && vial.text("lift.config", "").equals("Dynamic/Lift Objects/Throwing Vial")
                        && vial.text("use-action", "").contains("DamageRegionFromPoint"),
                "the arena carries the stock base Fire Vial item row its respawn pads use");
        var layout = new String(arena.layout(), java.nio.charset.StandardCharsets.ISO_8859_1);
        check(
                layout.contains("Clockworks/Floor, base/Trim/Trim In 01")
                        && !layout.contains("Clockworks/Floor, base/Trim In 01"),
                "every arena border tile uses its resolved stock Clockworks trim instead of the red-X placeholder");

        var returnPortal = arena.portals().triggers().stream()
                .filter(t -> t.destination() == 1500)
                .findFirst()
                .orElseThrow();
        check(returnPortal.entrance().equals("from_pvp_arena"), "the elevator targets the lab return entrance");
        var labEntrance = lab.portals().entrances().get("from_pvp_arena");
        check(
                labEntrance != null && lab.collision().walkable(labEntrance.x(), labEntrance.y()),
                "the return entrance is walkable");
        check(
                lab.portals().triggers().stream().anyMatch(t -> t.destination() == 1501),
                "the lab keeps its one-way elevator trigger to the arena");
        check(
                lab.content().entries().stream()
                        .noneMatch(e -> Arrays.asList(e.spec().text("tags", "").split(","))
                                .contains("pvp-spawn")),
                "the combat lab does not inherit PvP respawn pads");
        System.out.println(
                "PASS: 1501 accepts friendly fire, authors two opposite pvp-spawn pads, and returns through the elevator without leaking PvP rules into 1500");
    }

    private static boolean friendlyFire(org.tortodrone.core.world.SceneContent content) {
        var health = new SceneHealth(content);
        var damage = new FireCatalog.DataValue("Damage$Unblockable", Map.of("amount", 10f, "flags", 2));
        return health.hit(damage, 100).amount() > 0;
    }
}
