package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.util.*;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.core.world.SceneContent;
import org.tortodrone.core.world.ScenePickupState;

/** A native shared pickup is claimed inside its vacuum range and the claiming client draws the
 *  flight from the activation; the server leaves the authored position alone. */
public final class ScenePickupVacuumTest {
    public static void main(String[] args) throws Exception {
        var fields = new HashMap<>(Map.of(
                "native-type",
                "com.threerings.projectx.dungeon.data.actor.Pickup",
                "kind",
                "Pickup",
                "config",
                "Item/Consumable/Crowns/Copper Crown",
                "radius",
                ".2",
                "pickup-item",
                "Instant/Crown/Copper Crown",
                "vacuum-expansion",
                "2",
                "vacuum-speed",
                "8",
                "lifespan",
                "30000"));
        var world = new SceneEntities(
                new SceneContent(
                        List.of(new SceneContent.Entry("coin", 1, 0, 0, new SceneContent.Spec(fields))), Map.of()),
                SceneWeaponsTest.openTerrain());
        int born = world.actors().getFirst().created();
        var player = new ActorState(
                219, 1001, "Alice", 0, born, 0, 0, 0, 0, 0, new StarterCatalog.Model("Player", Map.of()));
        int claimedAt = born + 1000;
        world.advance(claimedAt, List.of(player));
        var claims = world.takePickups(player.id());
        check(claims.size() == 1, "a native pickup inside its vacuum expansion is claimed");
        int coin = claims.getFirst().entityId();
        check(world.actor(coin).x() == 1, "the server never steps a vacuumed pickup");
        world.advance(claimedAt + 100, List.of(player));
        check(world.actor(coin).x() == 1, "later ticks still leave the pickup at its authored position");

        world.completePickup(player.id(), coin, true);
        // One unit at vacuum-speed 8 is a 125 ms native flight, published after the commit.
        int destroyed = claimedAt + 100 + 125;
        var flying =
                world.actors().stream().filter(a -> a.id() == coin).findFirst().orElseThrow();
        check(
                flying.entity().pickup().equals(new ScenePickupState(player.clientOid(), claimedAt + 100)),
                "the committed pickup carries its native activation: "
                        + flying.entity().pickup());
        check(
                flying.entity().destroyed() == destroyed,
                "the shared actor survives until the client flight finishes: "
                        + flying.entity().destroyed());
        check(world.actor(coin) == null, "a committed pickup can no longer be claimed by anyone");

        world.advance(destroyed + 99, List.of(player));
        check(
                world.actors().stream().anyMatch(a -> a.id() == coin),
                "the shared actor stays published during its native flight");
        world.advance(destroyed + 100, List.of(player));
        check(
                world.actors().stream().noneMatch(a -> a.id() == coin),
                "the shared actor is removed once the native flight finishes");

        // A heart heals on contact, so it keeps the server-authoritative walk in.
        var heartFields = new HashMap<>(Map.of(
                "native-type",
                "com.threerings.projectx.dungeon.data.actor.Pickup",
                "kind",
                "Pickup",
                "config",
                "Item/Consumable/Hearts/Heart",
                "radius",
                ".2",
                "pickup-heal",
                "40",
                "vacuum-expansion",
                ".6",
                "vacuum-speed",
                "8",
                "lifespan",
                "120000"));
        var hearts = new SceneEntities(
                new SceneContent(
                        List.of(new SceneContent.Entry("heart", 1, 0, 0, new SceneContent.Spec(heartFields))),
                        Map.of()),
                SceneWeaponsTest.openTerrain());
        int heartBorn = hearts.actors().getFirst().created();
        int heart = hearts.actors().getFirst().id();
        var healer = new ActorState(
                220, 1002, "Bob", 0, heartBorn, 0, 0, 0, 0, 0, new StarterCatalog.Model("Player", Map.of()));
        hearts.advance(heartBorn + 1000, List.of(healer));
        hearts.advance(heartBorn + 1100, List.of(healer));
        check(hearts.actor(heart).x() < 1, "a heal pickup still walks toward contact on the server");
        System.out.println(
                "PASS: native vacuum claim in place, client activation after commit and removal at the authored flight end");
    }
}
