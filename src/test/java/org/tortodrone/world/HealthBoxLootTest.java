package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.util.*;
import org.tortodrone.core.world.SceneContent;

/**
 * Native treasure-health blocks run their own loot table: 84 % hearts, 12 % health capsules
 * and 4 % vitapods, whose native fallback is the hearts table. Only the tutorial variant is
 * the single deterministic heart the earlier code copied for every floor.
 */
public final class HealthBoxLootTest {
    private HealthBoxLootTest() {}

    public static void main(String[] args) throws Exception {
        var world = scene("Block/Treasure, Health");
        var block = world.entity(world.actors().getFirst().id());
        int stamp = 10_000;
        for (int drop = 0; drop < 400; drop++, stamp += 50) world.dropHeart(block, stamp);
        int hearts = 0, capsules = 0;
        for (var actor : world.actors()) {
            String name = actor.config().name();
            if (name.startsWith("Pickup/Capsule/")) capsules++;
            else if (name.startsWith("Item/Consumable/Hearts/")) hearts++;
        }
        int total = hearts + capsules;
        check(total == 400, "every treasure-health drop yields exactly one pickup, got " + total);
        check(capsules > 20 && capsules < 80, "roughly one drop in eight is a health capsule, got " + capsules);
        check(hearts > 300, "most drops are hearts, got " + hearts);

        var tutorial = scene("Block/Treasure, Health (Tutorial)");
        var tutorialBlock = tutorial.entity(tutorial.actors().getFirst().id());
        for (int drop = 0; drop < 20; drop++) tutorial.dropHeart(tutorialBlock, 20_000 + drop * 50);
        int tutorialDrops = 0;
        for (var actor : tutorial.actors())
            if (actor.config().name().startsWith("Item/Consumable/Hearts/")) tutorialDrops++;
        check(tutorialDrops == 20, "the tutorial block keeps its single deterministic heart, got " + tutorialDrops);

        System.out.println(
                "PASS: treasure-health blocks drop the native 84/12/4 heart, capsule and vitapod mix, and the tutorial block keeps its single heart");
    }

    private static SceneEntities scene(String config) throws Exception {
        var fields = new TreeMap<String, String>();
        fields.put("config", config);
        fields.put("native-type", "com.threerings.projectx.dungeon.data.actor.Block");
        fields.put("shape", "Square");
        fields.put("radius", "0.5");
        fields.put("block-hits", "1");
        return new SceneEntities(
                new SceneContent(
                        List.of(new SceneContent.Entry("Block", 0, 0, 0, new SceneContent.Spec(fields))), Map.of()),
                SceneWeaponsTest.openTerrain());
    }
}
