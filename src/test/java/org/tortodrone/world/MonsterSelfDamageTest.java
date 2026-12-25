package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.util.*;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.core.world.FireCatalog;
import org.tortodrone.core.world.SceneContent;

/** A body-centred region fire damages its victims, never the actor that owns it. */
public final class MonsterSelfDamageTest {
    public static void main(String[] args) throws Exception {
        var fields = new HashMap<String, String>();
        fields.putAll(Map.of(
                "config",
                "Fixture/SelfRegionMonster",
                "native-type",
                "com.threerings.projectx.dungeon.data.actor.Monster",
                "kind",
                "Monster",
                "health",
                "100",
                "damage-mask",
                "2",
                "radius",
                ".4",
                "speed",
                "0",
                "activate-time",
                "0"));
        fields.putAll(Map.of(
                "acquire-distance",
                "0",
                "attack-distance",
                "0",
                "turn-rate",
                "0",
                "impulse-level",
                "5",
                "defense.normal",
                "0"));
        var content = new SceneContent(
                List.of(new SceneContent.Entry("monster", 0, 0, 0, new SceneContent.Spec(fields))), Map.of());
        var world = new SceneEntities(content, SceneWeaponsTest.openTerrain());
        var hits = new ArrayList<SceneEntities.PlayerHit>();
        world.playerHits(hits::add);
        int id = world.actors().getFirst().id();
        int stamp = 5000;
        var knight = new ActorState(
                219,
                1001,
                "Fixture",
                256,
                stamp,
                1.2f,
                0,
                0,
                0,
                0,
                0,
                stamp,
                new StarterCatalog.Model("Fixture", Map.of()),
                false);
        world.advance(stamp, List.of(knight));
        float monsterX = world.actor(id).x(), monsterY = world.actor(id).y();

        var damage = new FireCatalog.DataValue(
                "com.threerings.projectx.dungeon.config.DamageConfig$Normal",
                List.of(
                        new FireCatalog.FieldValue("flags", "int", 2),
                        new FireCatalog.FieldValue("amount", "float", 30f)));
        var region = new FireCatalog.DataValue(
                "com.threerings.tudey.shape.config.ShapeConfig$Circle",
                List.of(new FireCatalog.FieldValue("radius", "float", 2f)));
        // The native melee/aura action fires its region from the monster's own centre.
        world.damage(
                new StarterCatalog.Model("DamageRegion", Map.of("damage", damage, "shape", region)),
                monsterX,
                monsterY,
                0,
                stamp + 1,
                id);
        world.advance(stamp + 50, List.of(knight));

        check(
                hits.size() == 1 && hits.getFirst().actor() == 219,
                "the body-centred region still damages the knight in reach: " + hits.size());
        check(
                world.actor(id).entity().health() == 1f,
                "the owning monster never damages itself: "
                        + world.actor(id).entity().health());
        check(
                world.actor(id).x() == monsterX && world.actor(id).y() == monsterY,
                "the owning monster is not pushed by its own region impulse: "
                        + world.actor(id).x()
                        + ","
                        + world.actor(id).y());

        // An explicit DamageTarget still resolves its named actor, which may be the source itself.
        hits.clear();
        world.damageTarget(new StarterCatalog.Model("DamageRegion", Map.of("damage", damage)), id, stamp + 100, id);
        check(
                world.actor(id).entity().health() == .7f,
                "explicit damage targeting keeps its own resolution: "
                        + world.actor(id).entity().health());

        System.out.println("PASS: region fires skip their owning actor while victims and explicit targets still apply");
    }
}
