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

        // Official hearts are the same native Pickup: the vacuum claims and activates them too.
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
                "failure-effect",
                "Player/Max Health",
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
        hearts.playerHeal((id, amount) -> id == 220 && amount == 40);
        int heartBorn = hearts.actors().getFirst().created();
        int heart = hearts.actors().getFirst().id();
        var healer = new ActorState(
                220, 1002, "Bob", 0, heartBorn, 0, 0, 0, 0, 0, new StarterCatalog.Model("Player", Map.of()));
        int healedAt = heartBorn + 1000;
        hearts.advance(healedAt, List.of(healer));
        var healed = hearts.actors().stream()
                .filter(a -> a.id() == heart)
                .findFirst()
                .orElseThrow();
        check(healed.x() == 1, "the server never steps a vacuumed heart");
        check(
                healed.entity().pickup().equals(new ScenePickupState(1002, healedAt)),
                "the healed heart carries the native activation: "
                        + healed.entity().pickup());
        check(
                healed.entity().destroyed() == healedAt + 125,
                "the heart survives the authored flight: " + healed.entity().destroyed());
        hearts.advance(healedAt + 125 + 100, List.of(healer));
        check(
                hearts.actors().stream().noneMatch(a -> a.id() == heart),
                "a healed heart is removed once its flight finishes");

        // A full-health knight leaves the heart where it is; it is not consumed or moved. The
        // native failure effect (the max-health text above the knight) fires once per range
        // entry, and the heart stays claimable for the retry that follows a heal.
        var full = new SceneEntities(
                new SceneContent(
                        List.of(new SceneContent.Entry("heart", 1, 0, 0, new SceneContent.Spec(heartFields))),
                        Map.of()),
                SceneWeaponsTest.openTerrain());
        var fired = new ArrayList<String>();
        var targets = new ArrayList<Integer>();
        var hurt = new boolean[] {false};
        full.playerHeal((id, amount) -> hurt[0]);
        full.effects((config, source, stamp) -> {
            fired.add(config.name());
            targets.add(source.id());
        });
        int fullBorn = full.actors().getFirst().created();
        int fullHeart = full.actors().getFirst().id();
        int fullAt = fullBorn + 1000;
        full.advance(fullAt, List.of(healer));
        check(
                full.actor(fullHeart) != null && full.actor(fullHeart).x() == 1,
                "a heart stays in place while the knight is at full health");
        check(
                fired.equals(List.of("Player/Max Health")) && targets.equals(List.of(healer.id())),
                "a full-health claim fires the native failure effect at the activator: " + fired + " " + targets);
        full.advance(fullAt + 100, List.of(healer));
        full.advance(fullAt + 200, List.of(healer));
        check(fired.size() == 1, "the failure effect is not repeated inside one range entry: " + fired);

        var away = new ActorState(
                220, 1002, "Bob", 0, fullBorn, 50, 0, 0, 0, 0, new StarterCatalog.Model("Player", Map.of()));
        full.advance(fullAt + 300, List.of(away));
        check(
                full.actor(fullHeart) != null,
                "leaving the vacuum radius does not consume a heart the knight could not take");
        full.advance(fullAt + 400, List.of(healer));
        check(fired.size() == 2, "re-entering the range reports the failure again: " + fired);

        // The knight is hurt now: the retry claims the heart on the next tick without moving.
        hurt[0] = true;
        full.advance(fullAt + 500, List.of(healer));
        var retried = full.actors().stream()
                .filter(a -> a.id() == fullHeart)
                .findFirst()
                .orElseThrow();
        check(
                retried.entity().pickup().equals(new ScenePickupState(1002, fullAt + 500)),
                "a hurt knight claims the heart it was standing on: "
                        + retried.entity().pickup());
        check(fired.size() == 2, "a successful retry fires no failure effect: " + fired);
        // A knight standing on a drop is still inside the vacuum: native PickupLogic activates
        // it and the claiming client draws the flight, so close range must not skip the travel.
        var near = new SceneEntities(
                new SceneContent(
                        List.of(new SceneContent.Entry("coin", .5f, 0, 0, new SceneContent.Spec(fields))), Map.of()),
                SceneWeaponsTest.openTerrain());
        int nearBorn = near.actors().getFirst().created();
        int nearCoin = near.actors().getFirst().id();
        var close = new ActorState(
                219, 1001, "Alice", 0, nearBorn, .2f, 0, 0, 0, 0, new StarterCatalog.Model("Player", Map.of()));
        int nearAt = nearBorn + 1000;
        near.advance(nearAt, List.of(close));
        check(near.takePickups(close.id()).size() == 1, "a native pickup under the knight's feet is still claimed");
        check(near.actor(nearCoin).x() == .5f, "a close-range claim leaves the shared actor in place");
        near.completePickup(close.id(), nearCoin, true);
        var flown = near.actors().stream()
                .filter(a -> a.id() == nearCoin)
                .findFirst()
                .orElseThrow();
        check(
                flown.entity().pickup() != null && flown.entity().pickup().playerOid() == close.clientOid(),
                "a close-range claim publishes the native activation for the client flight: "
                        + flown.entity().pickup());
        check(
                flown.entity().destroyed() == nearAt + 37,
                "a close-range flight keeps the actor published for its authored duration: "
                        + flown.entity().destroyed());
        System.out.println(
                "PASS: native vacuum claim in place, client activation after commit and removal at the authored flight end, hearts included");
    }
}
