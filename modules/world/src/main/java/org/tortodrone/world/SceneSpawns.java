package org.tortodrone.world;

import java.util.*;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.core.world.FireCatalog;
import org.tortodrone.core.world.MonsterType;
import org.tortodrone.core.world.SceneActions;
import org.tortodrone.core.world.SceneContent;
import org.tortodrone.core.world.ScenePortals;

/** Prepared actor creation for one scene instance: placed items, loot pickups, lifecycle
 *  templates, scripted batches and authorized admin groups. The entity model owns insertion,
 *  identity order and spatial bookkeeping. */
final class SceneSpawns {
    private final SceneEntities scene;
    private boolean soloRewards;
    private int sceneSpawnStamp, sceneSpawnCount;

    SceneSpawns(SceneEntities scene) {
        this.scene = scene;
    }

    record SpawnSource(SceneEntities scene, int id, int faction, String identity) {}
    /** Set for instances that never admit a second member (the private tutorial). */
    void soloRewards(boolean value) {
        soloRewards = value;
    }

    boolean soloRewards() {
        return soloRewards;
    }

    int itemActor(ActorState player, SceneContent.Spec actor, int stamp) {
        if (scene.entityCount() + scene.pendingCount() >= 4096) return 0;
        var spec = new SceneContent.Spec(new TreeMap<>(actor.fields()));
        var binding =
                new SceneContent.Entry("item:" + scene.nextEntityId(), player.x(), player.y(), player.rotation(), spec);
        var entity = scene.spawn(binding, spec, null, stamp);
        entity.faction = 0;
        return entity.id;
    }
    /** Create and carry the lift authored by a native lift-item use. */
    int liftItem(ActorState player, SceneContent.Spec lift, int stamp) {
        if (scene.entityCount() + scene.pendingCount() >= 4096) return 0;
        var binding =
                new SceneContent.Entry("item:" + scene.nextEntityId(), player.x(), player.y(), player.rotation(), lift);
        var entity = scene.spawn(binding, lift, null, stamp);
        if (!scene.carry(entity.id, player, stamp)) {
            scene.unlink(entity);
            return 0;
        }
        return entity.id;
    }
    /** Reclaim an item entity whose payment transaction was refused. */
    boolean pickup(StarterCatalog.Model specification, float x, float y, float rotation, int stamp) {
        if (specification == null
                || !(specification.arguments().get("fields") instanceof String json)
                || scene.entityCount() + scene.pendingCount() >= 4096) return false;
        try {
            if (!(org.tortodrone.core.Json.parse(json) instanceof Map<?, ?> raw)) return false;
            var fields = new HashMap<String, String>();
            for (var entry : raw.entrySet()) {
                if (!(entry.getKey() instanceof String key) || !(entry.getValue() instanceof String value))
                    return false;
                fields.put(key, value);
            }
            var spec = new SceneContent.Spec(fields);
            if (!spec.text("native-type", "").equals(PICKUP_NATIVE_TYPE)) return false;
            boolean item = !spec.text("pickup-item", "").isBlank(), heat = spec.integer("pickup-heat", 0) > 0;
            int heal = spec.integer("pickup-heal", 0);
            if ((item ? 1 : 0) + (heat ? 1 : 0) + (heal > 0 ? 1 : 0) != 1 || heal < 0 || heal > 1_000_000) return false;
            // Native party pickups pay every member. Heat claims already credit the whole
            // instance; an item/crown claim has one claimant, which is exact only when the
            // instance can never hold a second member.
            if (item && spec.flag("pickup-party", false) && !soloRewards) return false;
            scene.spawn(
                    new SceneContent.Entry("loot:" + scene.nextEntityId(), x, y, rotation, spec), spec, null, stamp);
            return true;
        } catch (java.io.IOException invalid) {
            throw new IllegalArgumentException("Invalid prepared loot actor", invalid);
        }
    }
    /** Run one shared loot table. A native per-member table pays every member its own award set,
     *  each with its own claim, so the one-claimant invariant stays intact outside a solo
     *  instance. Returns whether any entity was created. */
    boolean loot(String table, float x, float y, float rotation, int stamp, boolean perMember) {
        var shared = scene.loot().table(table);
        if (shared == null) return false;
        var resolved = shared.resolve(new org.tortodrone.core.world.LootTable.Context(
                scene.depth(), scene.random(), scene.loot()::table, scene.rewardScale()));
        if (resolved.isEmpty()) return false;
        boolean created = false;
        if (perMember) {
            for (var player : scene.occupants())
                if (scene.activePlayer(player.id())) created |= awards(resolved, x, y, rotation, stamp, player.id());
        } else created = awards(resolved, x, y, rotation, stamp, 0);
        return created;
    }

    /** A destroyed block's shared loot, resolved by the block's native config name. A native
     *  {@code TableSpawnPerMember} (the Sky Islands shrubs) resolves the table once per member. */
    void blockLoot(SceneEntity block, int stamp) {
        var table = scene.loot().block(block.config.name());
        if (table == null) return;
        float x = block.x + (float) Math.cos(block.rotation) * LOOT_OFFSET;
        float y = block.y + (float) Math.sin(block.rotation) * LOOT_OFFSET;
        boolean perMember = scene.loot().blockPerMember(block.config.name());
        for (int member : perMember ? activeMembers() : List.of(0)) {
            var resolved = table.resolve(new org.tortodrone.core.world.LootTable.Context(
                    scene.depth(), scene.random(), scene.loot()::table, scene.rewardScale()));
            awards(resolved, x, y, block.rotation, stamp, member);
        }
    }
    /** Native loot lands just in front of the actor that paid it. */
    private static final float LOOT_OFFSET = 0.4f;

    private boolean awards(
            List<org.tortodrone.core.world.LootTable.Award> awards,
            float x,
            float y,
            float rotation,
            int stamp,
            int member) {
        boolean created = false;
        int index = 0;
        for (var award : awards) {
            // Fan the awards around the source so a stack never hides a pickup under another.
            float angle = rotation + (float) (Math.PI * 2 * index / Math.max(1, awards.size()));
            if (index++ > 0) {
                x += (float) Math.cos(angle) * LOOT_SPREAD;
                y += (float) Math.sin(angle) * LOOT_SPREAD;
            }
            var profile = scene.loot().pickup(award.config());
            if (profile == null) continue;
            // A native capsule/vial carries a DungeonItemConfig, never an ActorConfig: "Pickup/
            // Vial/Fire Vial" has no actor of that name (measured against the installed client),
            // so publishing it as the actor config leaves the client with nothing to resolve.
            // Retail drops it as Item/Drop with the item, its colorized icon, Party, Scale Large
            // and Player/Full Inventory (captured wire, session 1cc68d1b), and the same item goes
            // to the temporary quickbar instead of the owned bag.
            var item = award.isItem() ? scene.content().items().get(award.item()) : null;
            var consumable = item != null
                    && (item.text("kind", "").equals("capsule")
                            || item.text("kind", "").equals("vial"));
            // A native party pickup (crowns, embers) pays every member, so outside a solo instance
            // each member gets its own claim. One claim still has exactly one claimant.
            boolean party = award.isItem() && "true".equals(profile.getOrDefault("pickup-party", "false"));
            var claimants = member > 0 ? List.of(member) : party && !soloRewards ? activeMembers() : List.of(0);
            for (int claimant : claimants) {
                var fields = new TreeMap<String, String>(profile);
                fields.put("native-type", PICKUP_NATIVE_TYPE);
                fields.put("config", award.config());
                fields.put("kind", "Pickup");
                fields.put("is-static", "true");
                fields.put("tags", "");
                if (award.isItem()) fields.put("pickup-item", award.item());
                else if (award.isHeat()) fields.put("pickup-heat", Integer.toString(award.heat()));
                else if (award.isHeal()) fields.put("pickup-heal", Integer.toString(award.heal()));
                if (consumable) {
                    fields.put("config", DROP_ACTOR);
                    fields.put("config.argument.Item", dropModel(award.item()));
                    fields.put("config.argument.Party", "boolean|" + party);
                    fields.put("config.argument.Scale", "string|Large");
                    fields.put("config.argument.Variant", "string|item");
                    fields.put("config.argument.Failure Effect", dropModel(DROP_FAILURE_EFFECT));
                    var texture = dropTexture(item);
                    if (texture != null) fields.put("config.argument.Texture", "model|" + texture);
                    fields.put("pickup-transient", "true");
                    fields.put("failure-effect", DROP_FAILURE_EFFECT);
                }
                if (claimant > 0) fields.put("pickup-member", Integer.toString(claimant));
                var spec = new SceneContent.Spec(fields);
                scene.spawn(
                        new SceneContent.Entry("loot:" + scene.nextEntityId(), x, y, rotation, spec),
                        spec,
                        null,
                        stamp);
                created = true;
            }
        }
        return created;
    }
    /** Native awards sit one pickup radius apart. */
    private static final float LOOT_SPREAD = 0.5f;

    /** Retail's item drop actor and the colorized icon texture it is drawn with. */
    private static final String DROP_ACTOR = "Item/Drop",
            DROP_TEXTURE = "2D/File/Colorized (Multiple)/Default",
            DROP_FAILURE_EFFECT = "Player/Full Inventory",
            COLORIZATION = "com.threerings.opengl.renderer.config.ColorizationConfig";

    /** {@code Item/Drop}'s Texture argument: the item's own icon file and colorizations. */
    private static String dropTexture(SceneContent.Spec item) {
        String file = item.text("icon-file", "");
        if (file.isEmpty()) return null;
        var arguments = new TreeMap<String, Object>();
        arguments.put("File", file);
        if (item.text("icon-colorizations", "").startsWith("{")) {
            var icon = item.model("icon-colorizations");
            if (icon != null && icon.arguments().get("colorizations") instanceof FireCatalog.ListValue list)
                arguments.put("Colorizations", new FireCatalog.ListValue(COLORIZATION, list.values()));
        }
        try {
            return FireCatalog.modelJson(new StarterCatalog.Model(DROP_TEXTURE, arguments));
        } catch (java.io.IOException invalid) {
            throw new IllegalArgumentException("Invalid native item icon", invalid);
        }
    }
    /** One prepared config argument holding a native config reference. */
    private static String dropModel(String config) {
        try {
            return "model|" + FireCatalog.modelJson(new StarterCatalog.Model(config, Map.of()));
        } catch (java.io.IOException invalid) {
            throw new IllegalArgumentException("Invalid native item reference", invalid);
        }
    }

    /** The native actor class every loot pickup is prepared as. */
    static final String PICKUP_NATIVE_TYPE = "com.threerings.projectx.dungeon.data.actor.Pickup";

    /** The native actor class a mineral deposit is prepared as. */
    static final String MINERAL_NATIVE_TYPE = "com.threerings.tudey.data.actor.Actor";

    /** A node's native Shutdown spawns its theme's deposit at the block's own position. */
    void mineral(SceneEntity block, int stamp) {
        var mineral = scene.loot().mineralNode(block.config.name());
        if (mineral == null) return;
        var deposit = mineral.roll(scene.depth(), scene.random());
        if (deposit == null) return;
        spawnMineral(
                new org.tortodrone.core.world.MineralCarry(
                        deposit.config(),
                        deposit.nameKey(),
                        mineral.inventory(),
                        mineral.color(),
                        deposit.size(),
                        deposit.count()),
                block.x,
                block.y,
                block.rotation,
                stamp,
                false);
    }

    /** Spawn a dropped mineral one native Toss Distance ahead of the knight that lost it. */
    void dropMineral(org.tortodrone.core.world.MineralCarry carry, ActorState player, int stamp) {
        float distance = 0.75f;
        spawnMineral(
                carry,
                player.x() + (float) Math.cos(player.rotation()) * distance,
                player.y() + (float) Math.sin(player.rotation()) * distance,
                player.rotation(),
                stamp,
                true);
    }

    private SceneEntity spawnMineral(
            org.tortodrone.core.world.MineralCarry carry,
            float x,
            float y,
            float rotation,
            int stamp,
            boolean decaying) {
        if (scene.entityCount() + scene.pendingCount() >= 4096) return null;
        var fields = new TreeMap<String, String>();
        fields.put("native-type", MINERAL_NATIVE_TYPE);
        fields.put("config", MINERAL_ACTOR);
        fields.put("kind", "Actor");
        fields.put("is-static", "true");
        fields.put("radius", "0.3");
        fields.put("collision-flags", "1");
        fields.put("collision-mask", "1");
        fields.put("interaction-action", "Lift");
        fields.put("mineral-config", carry.config());
        fields.put("config.argument.Meta Mineral", modelRef(new StarterCatalog.Model(carry.config(), Map.of())));
        fields.put("config.argument.Model", modelRef(carry.actorModel()));
        fields.put("config.argument.Description", modelRef(carry.description()));
        if (decaying) {
            fields.put("config.argument.Decaying", "boolean|true");
            fields.put("config.argument.Toss Distance", "float|0.75");
            fields.put("config.argument.Decay Interval", "float|6.0");
            fields.put("decay-lifetime", "6000");
        }
        var spec = new SceneContent.Spec(fields);
        var entity = scene.spawn(
                new SceneContent.Entry("mineral:" + scene.nextEntityId(), x, y, rotation, spec), spec, null, stamp);
        entity.mineral = carry;
        return entity;
    }

    /** {@code Mineral/Base}: the standing and dropped deposit actor. */
    private static final String MINERAL_ACTOR = "Mineral/Base";

    private static String modelRef(StarterCatalog.Model model) {
        try {
            return "model|" + FireCatalog.modelJson(model);
        } catch (java.io.IOException invalid) {
            throw new IllegalArgumentException("Invalid native mineral reference", invalid);
        }
    }

    /** Members that may hold a claim right now; a party award pays each of them. */
    private List<Integer> activeMembers() {
        var members = new ArrayList<Integer>();
        for (var player : scene.occupants()) if (scene.activePlayer(player.id())) members.add(player.id());
        return members;
    }

    /** A lifecycle graph may request a prepared entity, never an arbitrary native class.
     * Stage the actor: death callbacks may run while the damage target set is being iterated. */
    Object sceneActorSource(int source) {
        var parent = scene.entity(source);
        return parent == null || !parent.kind.equals("Monster")
                ? null
                : new SpawnSource(scene, source, parent.faction, "actor:" + source);
    }

    /** Spawn the highest-depth authored ActivateMonster band at the using actor's pose. */
    boolean activateMonster(
            List<FireCatalog.MonsterBand> bands, float x, float y, float rotation, int stamp, int owner) {
        if (bands == null
                || bands.isEmpty()
                || !Float.isFinite(x)
                || !Float.isFinite(y)
                || !Float.isFinite(rotation)
                || scene.entityCount() + scene.pendingCount() >= 4096
                || scene.nextEntityId() == Integer.MAX_VALUE) return false;
        FireCatalog.MonsterBand chosen = null;
        for (var band : bands) if (band.depth() <= scene.depth()) chosen = band;
        if (chosen == null) return false;
        var spec = new SceneContent.Spec(chosen.fields());
        if (!spec.text("kind", "").equals("Monster")
                || spec.text("native-type", "").isEmpty()) return false;
        var binding = new SceneContent.Entry("item:" + scene.nextEntityId(), x, y, rotation, spec);
        var entity = scene.spawn(binding, spec, null, stamp);
        entity.allied = true;
        entity.allyOwner = owner;
        return true;
    }

    boolean sceneActor(String template, float x, float y, float rotation, int stamp, Object source) {
        var spec = scene.content().actorTemplates().get(template);
        if (spec == null
                || !(source instanceof SpawnSource parent)
                || parent.scene() != scene
                || !scene.hasEntity(parent.id())
                || !Float.isFinite(x)
                || !Float.isFinite(y)
                || !Float.isFinite(rotation)
                || scene.entityCount() + scene.pendingCount() >= 4096
                || scene.nextEntityId() == Integer.MAX_VALUE) return false;
        if (sceneSpawnStamp != stamp) {
            sceneSpawnStamp = stamp;
            sceneSpawnCount = 0;
        }
        if (sceneSpawnCount >= 128) return false;
        var binding = new SceneContent.Entry("spawn:" + scene.nextEntityId(), x, y, rotation, spec);
        var entity = new SceneEntity(scene.nextEntityId(), stamp, binding, spec, null, scene.content());
        entity.faction = parent.faction();
        entity.scriptSource = parent.identity();
        if (spec.integer("activate-time", 0) > 0) entity.activity = 3;
        scene.stagePending(entity);
        scene.nextEntityId(scene.nextEntityId() + 1);
        sceneSpawnCount++;
        return true;
    }

    void generate(SceneEntity pad, int stamp) {
        var damage = pad.spec.model("generated-damage");
        boolean blocked = false;
        if (damage != null && damage.arguments().get("value") instanceof FireCatalog.DataValue) {
            for (var player : scene.occupants())
                if (pad.spec.contains(pad.x, pad.y, pad.rotation, player.x(), player.y(), ScenePortals.PAWN_RADIUS)) {
                    scene.damagePlayer(new SceneEntities.PlayerHit(
                            player.id(), damage.arguments().get("value"), stamp, 0));
                    blocked = true;
                }
        }
        if (blocked) {
            pad.nextGeneration = stamp + pad.spec.integer("delay", 0);
            return;
        }
        scene.spawn(pad.binding, pad.spec.child(), pad, stamp);
        pad.count++;
        pad.nextGeneration = 0;
        pad.flags &= ~4;
    }
    /**
     * Spawn catalogue-backed monsters for an authorized administrator. The complete request is
     * validated before insertion, so an unknown/unsupported type, blocked position or room/cap
     * refusal never leaves a partial group behind. This is the same creation path as scene
     * placement and waves.
     */
    int monsters(String reference, float x, float y, float rotation, int count, float radius, int stamp)
            throws java.io.IOException {
        if (count < 1 || count > scene.maxAliveMonsters())
            throw new java.io.IOException("Count must be between 1 and " + scene.maxAliveMonsters());
        if (!Float.isFinite(radius) || radius < 0 || radius > SceneEntities.MAX_ADMIN_SPAWN_RADIUS)
            throw new java.io.IOException("Radius must be between 0 and " + SceneEntities.MAX_ADMIN_SPAWN_RADIUS);
        if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(rotation))
            throw new java.io.IOException("Invalid monster spawn position");
        MonsterType type = scene.monsters.resolveSpawnable(reference);
        int alive = scene.liveMonsters();
        if (alive + count > scene.maxAliveMonsters())
            throw new java.io.IOException(
                    "The scene already has " + alive + " live monsters; the limit is " + scene.maxAliveMonsters());
        if ((long) scene.entityCount() + scene.pendingCount() + count >= 4096
                || (long) scene.nextEntityId() + count > Integer.MAX_VALUE)
            throw new java.io.IOException("The scene has no room for new actors");
        var fields = scene.monsters.fields(type);
        var points = new ArrayList<ScenePathing.Point>(count);
        for (int index = 0; index < count; index++) {
            float angle = (float) (Math.PI * 2 * index / count);
            float px = x + (count == 1 ? 0 : radius * (float) Math.cos(angle));
            float py = y + (count == 1 ? 0 : radius * (float) Math.sin(angle));
            if (!scene.terrain().walkable(px, py))
                throw new java.io.IOException("Spawn position is outside walkable terrain");
            if (!scene.staticCollision().isEmpty()
                    && (!scene.staticCollision().floorSupported(px, py)
                            || scene.staticCollision()
                                    .penetration(scene.pawnCollisionMask(), px, py, ScenePortals.PAWN_RADIUS)
                                    .present())) throw new java.io.IOException("Spawn position is blocked");
            points.add(new ScenePathing.Point(px, py));
        }
        var created = new ArrayList<SceneEntity>(count);
        try {
            for (var point : points) {
                var binding = new SceneContent.Entry(
                        "admin:" + scene.nextEntityId(), point.x(), point.y(), rotation, new SceneContent.Spec(fields));
                var entity = scene.spawn(binding, binding.spec(), null, stamp);
                entity.monsterType = type.id();
                created.add(entity);
            }
        } catch (RuntimeException failed) {
            for (var entity : created) scene.despawn(entity);
            throw failed;
        }
        return created.size();
    }

    boolean scripted(SceneActions.Spawn actor, int stamp, String source, String activator) {
        List<ActorState> origins;
        if (actor.activatorLocation()) {
            var origin = scene.occupants().stream()
                    .filter(player -> activator.equals("actor:" + player.id()))
                    .findFirst()
                    .orElse(null);
            if (origin == null) origin = scene.scriptSource(activator, stamp);
            if (origin == null) return false;
            origins = List.of(origin);
        } else if (actor.locationTag().isEmpty()) {
            if (source.startsWith("entry:")) {
                String key = source.substring(6);
                var entry = scene.content().entries().stream()
                        .filter(e -> e.key().equals(key))
                        .findFirst()
                        .orElse(null);
                if (entry == null) return false;
                origins = List.of(scene.entrySource(entry, stamp));
            } else {
                var origin = scene.scriptSource(source, stamp);
                if (origin == null) return false;
                origins = List.of(origin);
            }
        } else origins = scene.taggedSources(actor.locationTag(), stamp);
        if (origins.isEmpty()
                || origins.size() > 256
                || scene.entityCount() + scene.pendingCount() + origins.size() > 4096) return false;
        var spec = new SceneContent.Spec(actor.fields());
        var staged = new ArrayList<SceneEntity>();
        int next = scene.nextEntityId();
        for (var origin : origins) {
            var binding = new SceneContent.Entry("spawn:" + next, origin.x(), origin.y(), origin.rotation(), spec);
            var entity = new SceneEntity(next++, stamp, binding, spec, null, scene.content());
            entity.scriptSource = source;
            // A signal-triggered spawn inherits the handler's signal name for a scripted
            // actor whose activation handler names it (Crash Site's end-knights squad).
            String signal = scene.actions().activeSignal();
            if (entity.script != null && !signal.isEmpty() && signal.equals(spec.text("script.activate-signal", "")))
                entity.scriptActivated = true;
            // Every prepared Monster with an activate time plays its emerge animation on spawn,
            // including a scripted anchor's Retrode (spawned with activate=false but
            // activate-time=2000), matching SceneEntities.spawn and sceneActor.
            String nativeType = spec.text("native-type", "");
            String kind = nativeType.substring(nativeType.lastIndexOf('.') + 1);
            if (kind.equals("Monster") && spec.integer("activate-time", 0) > 0) entity.activity = 3;
            staged.add(entity);
        }
        // Validate the whole selection before publication; a failed batch changes no actor IDs.
        for (var entity : staged) scene.insert(entity);
        scene.nextEntityId(next);
        return true;
    }
}
