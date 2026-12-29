package org.tortodrone.world;

import java.util.*;
import org.tortodrone.core.character.StarterCatalog;

/** Native treasure-health loot: the tutorial depth table's value draw and heart-tier spend.
 *  Spawns only prepared Pickup actors through the entity model. */
final class HeartDrops {
    private final SceneEntities scene;

    HeartDrops(SceneEntities scene) {
        this.scene = scene;
    }

    /** Native Treasure Health block: run the block's official loot table (Treasure/Block/
     *  Treasure, Health is a RandomEntry of 84 hearts, 12 health capsules and 4 vitapods, and
     *  only the tutorial variant is the single deterministic heart). The hearts branch runs
     *  Treasure/Health/Treasure Health, Hearts → Treasure/Health/Value/Hearts exactly like the
     *  TableSpawnPerMember its destruction action carries: one value draw from the depth
     *  entries (bounds interpolated between bands, drawn gaussian at the spread's mean
     *  0.43/dev 0.25, clamped, then the table's -1 value offset), spent largest heart tier
     *  first, each tier composing its actors from its own depth band. The vitapod branch keeps
     *  the hearts table as its native fallback. */
    void drop(SceneEntity e, int stamp) {
        // Every value on this path resolves at the floor's depth, never a fixed band.
        int depth = scene.depth();
        // The tutorial floor runs at depth 0, where the bounds are both 2 and the draw is
        // deterministically one tier-1 Heart.
        if (e.config.name().endsWith("(Tutorial)")) {
            hearts(e, stamp, depth);
            return;
        }
        double roll = scene.random().nextDouble() * (HEART_WEIGHT + CAPSULE_WEIGHT + VITAPOD_WEIGHT);
        if (roll < HEART_WEIGHT || roll >= HEART_WEIGHT + CAPSULE_WEIGHT) hearts(e, stamp, depth);
        else capsule(e, stamp, depth);
    }

    /** Table weights as authored: 84 hearts, 12 capsules, 4 vitapods. */
    private static final int HEART_WEIGHT = 84;

    private static final int CAPSULE_WEIGHT = 12;

    private static final int VITAPOD_WEIGHT = 4;

    /** Native Treasure/Health/Monster Health, mini|small|medium|large: a shared TableSpawn of an
     *  OptionalEntry over the Treasure/Health/Value/Hearts ladder, rolled once at the corpse. A
     *  successful roll supplies the native party heart to every active member. */
    void monster(SceneEntity e, int stamp, String size) {
        double chance = switch (size) {
            case "mini" -> 0.20;
            case "small" -> 0.25;
            case "medium" -> 0.30;
            default -> 1.0;
        };
        int[][] bands = switch (size) {
            case "mini" -> MINI_HEART_DEPTH;
            case "small" -> SMALL_HEART_DEPTH;
            case "medium" -> MEDIUM_HEART_DEPTH;
            default -> LARGE_HEART_DEPTH;
        };
        // Native Health (Sized) is a shared TableSpawn: one roll decides the whole party's heart
        // actor, whose DungeonActorConfig$Pickup.party=true makes it available to each member.
        var members = new ArrayList<Integer>();
        for (var player : scene.occupants()) if (scene.activePlayer(player.id())) members.add(player.id());
        if (members.isEmpty() || scene.random().nextDouble() >= chance) return;
        int value = value(scene.depth(), bands);
        for (int member : members) heartsValue(e, stamp, scene.depth(), member, value);
    }

    private void hearts(SceneEntity e, int stamp, int depth) {
        hearts(e, stamp, depth, 0, HEART_DEPTH);
    }

    private void hearts(SceneEntity e, int stamp, int depth, int member) {
        hearts(e, stamp, depth, member, HEART_DEPTH);
    }

    private void hearts(SceneEntity e, int stamp, int depth, int member, int[][] bands) {
        heartsValue(e, stamp, depth, member, value(depth, bands));
    }

    private void heartsValue(SceneEntity e, int stamp, int depth, int member, int value) {
        for (int tier = HEART_TIERS; tier >= 1; tier--)
            while (value >= tier) {
                value -= tier;
                for (String config : heartTierActors(tier, depth)) spawnHeart(e, stamp, config, member);
            }
    }

    /** Treasure/Health/Treasure Health, Capsules: one capsule by depth band. */
    private void capsule(SceneEntity e, int stamp, int depth) {
        spawnItem(
                e,
                stamp,
                depth >= 18
                        ? "Pickup/Capsule/Ultra Health Capsule"
                        : depth >= 8 ? "Pickup/Capsule/Super Health Capsule" : "Pickup/Capsule/Health Capsule");
    }
    /** The tutorial table's ValueDepthEntry bands {depth, min, max}. */
    private static final int[][] HEART_DEPTH = {{0, 2, 2}, {8, 2, 5}, {9, 3, 4}, {18, 3, 6}, {19, 3, 7}, {30, 4, 9}};

    /** Treasure/Health/Monster Health, mini|small|medium|large: each authors its own bands. */
    private static final int[][] MINI_HEART_DEPTH = {{0, 0, 1}, {8, 0, 2}, {9, 0, 2}, {18, 1, 2}, {19, 1, 2}, {30, 1, 3}
    };

    private static final int[][] SMALL_HEART_DEPTH = {
        {0, 0, 2}, {8, 0, 3}, {9, 0, 3}, {18, 1, 3}, {19, 1, 4}, {30, 1, 6}
    };
    private static final int[][] MEDIUM_HEART_DEPTH = {
        {0, 0, 2}, {8, 1, 3}, {9, 1, 2}, {18, 1, 4}, {19, 1, 5}, {30, 2, 7}
    };
    private static final int[][] LARGE_HEART_DEPTH = {
        {0, 1, 2}, {8, 1, 5}, {9, 2, 4}, {18, 2, 6}, {19, 2, 7}, {30, 3, 9}
    };

    private static final int HEART_TIERS = 3;
    /** ValueDepthListEntry.b: pick the band at the scene depth, interpolate its bounds toward
     *  the next band, draw a gaussian at the spread (mean 0.43, dev 0.25 of max-min), clamp,
     *  then apply the table's -1 value offset. */
    int value(int depth) {
        return value(depth, HEART_DEPTH);
    }

    private int value(int depth, int[][] depthBands) {
        float min = 0, max = 0;
        for (int i = depthBands.length - 1; i >= 0; i--) {
            if (depthBands[i][0] > depth) continue;
            min = depthBands[i][1];
            max = depthBands[i][2];
            if (i + 1 >= depthBands.length || depth == depthBands[i][0]) break;
            float portion = (float) (depth - depthBands[i][0]) / (depthBands[i + 1][0] - depthBands[i][0]);
            min += portion * (depthBands[i + 1][1] - min);
            max += portion * (depthBands[i + 1][2] - max);
            break;
        }
        float spread = max - min;
        int value = Math.round((float) scene.random().nextGaussian(spread * 0.43f + min, spread * 0.25f));
        value = Math.max((int) min, Math.min((int) max, value));
        return value - 1;
    }
    /** The tier spend's actor composition per depth band, from Treasure/Health/Value/Heart 1-3:
     *  tier 2 and 3 tables compose plain Hearts below depth 9, the larger Heart actor from
     *  9 to 18, and at depth 19+ tier 3 is one Heart 3 while tier 2 returns to two Hearts. */
    private static String[] heartTierActors(int tier, int depth) {
        return switch (tier) {
            case 1 -> new String[] {"Item/Consumable/Hearts/Heart"};
            case 2 ->
                depth < 9 || depth >= 19
                        ? new String[] {"Item/Consumable/Hearts/Heart", "Item/Consumable/Hearts/Heart"}
                        : new String[] {"Item/Consumable/Hearts/Heart 2"};
            default ->
                depth < 9
                        ? new String[] {
                            "Item/Consumable/Hearts/Heart",
                            "Item/Consumable/Hearts/Heart",
                            "Item/Consumable/Hearts/Heart"
                        }
                        : depth < 19
                                ? new String[] {"Item/Consumable/Hearts/Heart 2", "Item/Consumable/Hearts/Heart"}
                                : new String[] {"Item/Consumable/Hearts/Heart 3"};
        };
    }
    /** The native heart pickups: Item/Consumable/Hearts/Heart tiers heal 40/80/120 on the vacuum
     *  claim and report the max-health failure effect when the activator is already full. */
    private void spawnHeart(SceneEntity e, int stamp, String config, int member) {
        int heal = config.endsWith("Heart 2") ? 80 : config.endsWith("Heart 3") ? 120 : 40;
        var fields = pickup(e, config);
        fields.put("pickup-heal", Integer.toString(heal));
        fields.put("failure-effect", FAILURE_EFFECT);
        if (member > 0) fields.put("pickup-member", Integer.toString(member));
        spawn(e, stamp, fields);
    }

    /** DungeonActorConfig$Pickup.failureEffect on every heart tier: EffectConfig Player/Max Health,
     *  the one-second transient text the client attaches above the activator. */
    private static final String FAILURE_EFFECT = "Player/Max Health";

    /** A capsule pickup grants its item on claim; the claim settles like any other loot. */
    private void spawnItem(SceneEntity e, int stamp, String config) {
        var fields = pickup(e, config);
        fields.put("pickup-item", config);
        spawn(e, stamp, fields);
    }

    private TreeMap<String, String> pickup(SceneEntity e, String config) {
        var fields = new TreeMap<String, String>();
        fields.put("config", config);
        fields.put("native-type", "com.threerings.projectx.dungeon.data.actor.Pickup");
        fields.put("shape", "Circle");
        fields.put("radius", "0.4");
        fields.put("vacuum-expansion", "0.6");
        fields.put("vacuum-speed", "8");
        fields.put("lifespan", "120000");
        return fields;
    }

    private void spawn(SceneEntity e, int stamp, TreeMap<String, String> fields) {
        try {
            var json = org.tortodrone.core.Json.stringify(fields);
            scene.spawnPickup(new StarterCatalog.Model("Pickup", Map.of("fields", json)), e.x, e.y, e.rotation, stamp);
        } catch (java.io.IOException invalid) {
            throw new IllegalStateException("Invalid prepared heart pickup", invalid);
        }
    }
}
