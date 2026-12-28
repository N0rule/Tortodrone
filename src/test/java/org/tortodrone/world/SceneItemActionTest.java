package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.util.*;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.core.world.FireCatalog;
import org.tortodrone.core.world.LootCatalog;
import org.tortodrone.core.world.SceneContent;
import org.tortodrone.core.world.SceneDamage;
import org.tortodrone.core.world.SceneHealth;
import org.tortodrone.resources.SceneCatalog;

/** Stock gallery capsules execute their prepared native action graphs against scene runtime. */
public final class SceneItemActionTest {
    private static final List<String> GALLERY_CAPSULES = List.of(
            "Pickup/Capsule/Orbital Barrier/Fire Barrier, Ultra",
            "Pickup/Capsule/Orbital Barrier/Freeze Barrier, Ultra",
            "Pickup/Capsule/Orbital Barrier/Shock Barrier, Ultra",
            "Pickup/Capsule/Orbital Barrier/Poison Barrier, Ultra",
            "Pickup/Capsule/Orbital Line",
            "Pickup/Capsule/Blazing Speed",
            "Pickup/Capsule/Mecha Knight Kit",
            "Pickup/Capsule/Artillery Beacon",
            "Pickup/Capsule/Auto Turret Kit");
    private static final String MECHA_0 =
            "Character/NPC/Monster/Construct/Mecha Knight Bodyguard/Sword/Mecha Knight Bodyguard";
    private static final String MECHA_1 = MECHA_0 + " 1";
    private static final String MECHA_2 = MECHA_0 + " 2";
    private static final String TURRET =
            "Dynamic/Energy-Consuming Objects/Crates/Turret, Auto - Railgun/Railgun (Spiral Order)";
    private static final String CUBE_0 = "Character/NPC/Monster/Slime/Companion Cube/Companion Cube 1";
    private static final String CUBE_1 = "Character/NPC/Monster/Slime/Companion Cube/Companion Cube 2";
    private static final String CUBE_2 = "Character/NPC/Monster/Slime/Companion Cube/Companion Cube 3";
    private static final int PLAYER_ID = 219;
    private static final int STAMP = 2000;

    public static void main(String[] args) throws Exception {
        var map = SceneCatalog.load(org.tortodrone.support.ContentFixture.path("maps"))
                .scene(294);
        var content = map.content();
        catalogue(content);
        blazingSpeed(content);
        orbitalDamage(content, "Pickup/Capsule/Orbital Barrier/Fire Barrier, Ultra", 2, false);
        orbitalDamage(content, "Pickup/Capsule/Orbital Line", 4, true);
        artilleryBeacon(content);
        alliedSpawns(content);
        depthBands(content);
        safeDeathActions(content);
        safeUnsupportedChild();
        System.out.println(
                "PASS: stock gallery capsules execute native status, orbital, beacon, timed, and allied-spawn graphs with safe nested refusals");
    }

    private static void catalogue(SceneContent content) throws Exception {
        var document = (Map<?, ?>) org.tortodrone.core.Json.parseCatalog(
                java.nio.file.Files.readString(java.nio.file.Path.of("content/_internal/item-actions.json")));
        var actions = (Map<?, ?>) document.get("actions");
        check(
                actions != null && actions.size() >= 36,
                "the prepared item catalogue carries every supported stock capsule graph");
        var supported = new HashSet<String>();
        for (var entry : actions.entrySet()) {
            String config = (String) entry.getKey();
            supported.add(config);
            var action = FireCatalog.actionJson((String) entry.getValue());
            check(SceneWeapons.usable(action), "prepared capsule action is executable: " + config);
        }
        for (var entry : content.items().entrySet()) {
            if (!supported.contains(entry.getKey())) continue;
            check(
                    SceneWeapons.usable(FireCatalog.actionJson(entry.getValue().text("use-action", ""))),
                    "scene item overlay carries the executable action: " + entry.getKey());
        }
        for (String config : GALLERY_CAPSULES) itemAction(content, config);
        var refusal = content.items().get("Pickup/Capsule/Slime/Luck Potion");
        boolean refusalExecutable = refusal != null
                && !refusal.text("use-action", "").isBlank()
                && SceneWeapons.usable(FireCatalog.actionJson(refusal.text("use-action", "")));
        check(!refusalExecutable, "an unsupported stock capsule remains without an executable graph");
    }

    private static FireCatalog.Action itemAction(SceneContent content, String config) throws Exception {
        var spec = content.items().get(config);
        check(spec != null, "prepared scene carries the gallery capsule: " + config);
        check(spec.text("kind", "").equals("capsule"), "gallery item is a native capsule: " + config);
        var graph = spec.text("use-action", "");
        check(!graph.isBlank(), "gallery capsule carries a native use action: " + config);
        var action = FireCatalog.actionJson(graph);
        check(SceneWeapons.usable(action), "gallery capsule graph is executable: " + config);
        return action;
    }

    private static void blazingSpeed(SceneContent content) throws Exception {
        var action = itemAction(content, "Pickup/Capsule/Blazing Speed");
        var terrain = SceneWeaponsTest.openTerrain();
        var weapons = new SceneWeapons(terrain);
        var pet = new ArrayList<SceneWeapons.PetAction>();
        weapons.petActions(pet::add);
        var player = player(STAMP, 5.5f, -12.5f);
        check(weapons.fire(action, player, STAMP), "Blazing Speed executes its native compound action");
        check(
                pet.size() == 2
                        && pet.stream()
                                .allMatch(p -> p.kind() == FireCatalog.Kind.APPLY_STATUS && p.owner() == player.id()),
                "Blazing Speed applies exactly its two authored activator statuses");
        var refs = pet.stream()
                .map(p -> (StarterCatalog.Model) p.config().arguments().get("reference"))
                .toList();
        check(refs.stream().anyMatch(ref -> ref.name().equals("Buff")), "Blazing Speed applies its native speed buff");
        check(
                refs.stream().anyMatch(ref -> ref.name().equals("Pickup/Blazing Speed")),
                "Blazing Speed applies its native burning status");
        var health = new SceneHealth(content);
        for (var applied : pet) {
            var arguments = applied.config().arguments();
            health.condition((StarterCatalog.Model) arguments.get("reference"), arguments.get("data"), STAMP);
        }
        check(health.status().conditions().size() == 2, "both Blazing Speed conditions reach the knight");
        check(
                Math.abs(health.status().modifiers().speed() - 1.667f) < .01f,
                "Blazing Speed applies the native 66.7 percent movement buff");
        var shots = projectiles(weapons);
        check(shots.size() == 1, "Blazing Speed emits its native orbital effect");
        var orbital = shots.getFirst().projectile();
        check(
                orbital.nativeType().equals("ORBITAL")
                        && orbital.config().name().equals("Orbital/Blazing Speed"),
                "Blazing Speed uses the stock orbital config");
        check(
                orbital.orbit() != null && orbital.orbit().followId() == player.id(),
                "Blazing Speed orbital follows its activator");
        weapons.advance(STAMP + 6000, List.of(player));
        check(
                projectiles(weapons).getFirst().projectile().destroyed() == STAMP + 6000,
                "Blazing Speed orbital expires at its authored lifetime");
    }

    private static void orbitalDamage(SceneContent content, String config, int expectedShots, boolean overlap)
            throws Exception {
        var action = itemAction(content, config);
        var terrain = SceneWeaponsTest.openTerrain();
        float x = 5.5f, y = -12.5f;
        float hostileY = y;
        float alliedX = overlap ? x + 1f : x - 1f;
        float alliedY = overlap ? y + .05f : y;
        var entries =
                List.of(monster("hostile", x + 1f, hostileY, 3, false), monster("ally", alliedX, alliedY, 3, true));
        var world = new SceneEntities(content.withEntries(entries), terrain);
        var weapons = new SceneWeapons(terrain);
        weapons.targets(world);
        var hits = new ArrayList<SceneEntities.PlayerHit>();
        world.playerHits(hits::add);
        var player = player(STAMP, x, y);
        world.advance(STAMP, List.of(player));
        check(weapons.fire(action, player, STAMP), config + " executes its native orbital compound");
        var shots = projectiles(weapons);
        check(shots.size() == expectedShots, config + " emits every authored orbital projectile");
        float hostileBefore = world.entity(id(world, "hostile")).health;
        float allyBefore = world.entity(id(world, "ally")).health;
        world.damage(damageRegion(50f, 2, 3f), x + 1f, y, 0, STAMP + 1, player.id());
        check(
                world.entity(id(world, "hostile")).health < hostileBefore,
                config + " player-side region damage reaches a hostile monster");
        check(
                world.entity(id(world, "ally")).health == allyBefore,
                config + " player-side region damage ignores an allied monster");
        weapons.advance(STAMP + 1, List.of(player));
        check(
                world.entity(id(world, "hostile")).health < hostileBefore,
                config + " orbital signal damages a hostile monster");
        check(
                world.entity(id(world, "ally")).health == allyBefore,
                config + " orbital signal does not damage an allied monster");
        check(!playerDamaged(content, hits), config + " never damages the casting knight");
    }

    private static void artilleryBeacon(SceneContent content) throws Exception {
        var action = itemAction(content, "Pickup/Capsule/Artillery Beacon");
        var terrain = SceneWeaponsTest.openTerrain();
        float x = 5.5f, y = -12.5f;
        var entries = List.of(monster("hostile", x, y, 3, false, 3f), monster("ally", x, y, 3, true, 3f));
        var world = new SceneEntities(content.withEntries(entries), terrain);
        var weapons = new SceneWeapons(terrain);
        weapons.targets(world);
        var hits = new ArrayList<SceneEntities.PlayerHit>();
        world.playerHits(hits::add);
        var player = player(STAMP, x, y);
        world.advance(STAMP, List.of(player));
        check(weapons.fire(action, player, STAMP), "Artillery Beacon executes its native timer action");
        check(weapons.actors().size() == 1, "Artillery Beacon places one beacon actor");
        check(
                weapons.actors().getFirst().projectile().config().name().equals("Bomb/Artillery Strike/Beacon"),
                "Artillery Beacon uses its stock beacon config");
        float hostileBefore = world.entity(id(world, "hostile")).health;
        float allyBefore = world.entity(id(world, "ally")).health;
        weapons.advance(STAMP + 1999, List.of(player));
        check(weapons.actors().size() == 1, "Artillery Beacon waits for its first authored 2000 ms interval");
        weapons.advance(STAMP + 2000, List.of(player));
        var shells = projectiles(weapons).stream()
                .filter(a -> a.projectile().config().name().equals("Bomb/Artillery Strike/Artillery Shell"))
                .toList();
        check(shells.size() == 1, "Artillery Beacon spawns its native artillery shell at 2000 ms");
        weapons.advance(STAMP + 3000, List.of(player));
        check(
                world.entity(id(world, "hostile")).health < hostileBefore,
                "Artillery shell detonation damages a hostile monster");
        check(
                world.entity(id(world, "ally")).health == allyBefore,
                "Artillery shell detonation does not damage an allied monster");
        check(!playerDamaged(content, hits), "Artillery shell detonation does not damage the casting knight");
    }

    private static void alliedSpawns(SceneContent content) throws Exception {
        var mecha = spawnAlly(content, "Pickup/Capsule/Mecha Knight Kit", 0);
        check(mecha.ally.config.name().equals(MECHA_0), "Mecha Knight Kit spawns its depth-zero bodyguard");
        checkAllied(mecha, "Mecha Knight Kit");
        var mechaAttacks = new HashSet<Integer>();
        mecha.ally.targeting.modes().forEach(mode -> mechaAttacks.add(mode.attack()));
        check(
                mechaAttacks.equals(Set.of(2, 3, 4, 5, 7)),
                "Mecha Knight targeting selects only its executable attack slots");
        check(
                Math.abs(mecha.ally.follow.maximum() - 3f) < .001f,
                "Mecha Knight follows its party within the native three-unit bound");

        var turret = spawnAlly(content, "Pickup/Capsule/Auto Turret Kit", 0);
        check(turret.ally.config.name().equals(TURRET), "Auto Turret Kit spawns its stock Railgun turret");
        checkAllied(turret, "Auto Turret Kit");
        check(
                turret.ally.targeting.modes().size() == 1
                        && turret.ally.targeting.modes().getFirst().attack() == 0
                        && Math.abs(turret.ally.targeting.modes().getFirst().range() - 15f) < .001f,
                "Auto Turret targets with its native 15-unit Railgun reach");

        var cube = spawnAlly(content, "Pickup/Capsule/Ocarina of Slime", 0);
        check(cube.ally.config.name().equals(CUBE_0), "Ocarina of Slime spawns its first Companion Cube");
        checkAllied(cube, "Ocarina of Slime");
        check(
                cube.ally.targeting.modes().size() == 1
                        && cube.ally.targeting.modes().getFirst().attack() == 0
                        && Math.abs(cube.ally.targeting.modes().getFirst().range() - 1f) < .001f,
                "Companion Cube targets with its native one-unit reach");

        noFriendlyFire(turret);
        hostileTargeting(content);
    }

    private static void checkAllied(AllyWorld scenario, String name) {
        check(
                scenario.ally.allied && scenario.ally.allyOwner == scenario.player.id(),
                name + " spawns allied to its owner");
        check(
                (scenario.world.actor(scenario.ally.id).flags() & 1024) != 0,
                name + " publishes the native Monster.ALLIED flag");
        check(
                scenario.ally.targeting != null
                        && scenario.ally.targeting.monsterMask() == 2
                        && !scenario.ally.targeting.includePlayers(),
                name + " uses hostile-monster targeting without player inclusion");
        check(
                scenario.ally.follow != null
                        && scenario.ally.follow.minimum() == 0f
                        && Math.abs(scenario.ally.follow.maximum() - 3f) < .001f,
                name + " binds its party follow routine");
    }

    private static void noFriendlyFire(AllyWorld scenario) {
        var world = scenario.world;
        var player = scenario.player;
        int stamp = STAMP + 10;
        world.advance(stamp, List.of(player));
        var hits = new ArrayList<SceneEntities.PlayerHit>();
        world.playerHits(hits::add);
        float before = scenario.ally.health;
        world.damage(damageRegion(50f, 4, 3f), scenario.ally.x, scenario.ally.y, 0, stamp, player.id());
        check(
                scenario.ally.health == before,
                "player-side damage ignores the allied capsule monster even through its damage mask");
        hits.clear();
        world.damage(damageRegion(50f, 4, 3f), player.x(), player.y(), 0, stamp, scenario.ally.id);
        check(hits.isEmpty(), "allied capsule monster damage never reaches its knight");
    }

    private static void hostileTargeting(SceneContent content) throws Exception {
        var action = itemAction(content, "Pickup/Capsule/Auto Turret Kit");
        var terrain = SceneWeaponsTest.openTerrain();
        float x = 5.5f, y = -12.5f;
        var friendly = monster("friendly", x + .5f, y, 3, true);
        var hostile = monster("hostile", x + 3f, y, 3, false);
        var world = new SceneEntities(content.withEntries(List.of(friendly, hostile)), terrain);
        var weapons = new SceneWeapons(terrain);
        weapons.targets(world);
        var player = player(STAMP, x, y);
        check(weapons.fire(action, player, STAMP), "Auto Turret Kit activates in a populated world");
        var turret = world.entityValues().stream()
                .filter(e -> e.config.name().equals(TURRET))
                .findFirst()
                .orElseThrow();
        int hostileId = id(world, "hostile");
        int friendlyId = id(world, "friendly");
        for (int stamp = STAMP; stamp < STAMP + 4000; stamp += 50) world.advance(stamp, List.of(player));
        check(
                turret.target == hostileId && turret.target != player.id() && turret.target != friendlyId,
                "allied turret acquires the hostile monster instead of its knight or fellow ally");
        check((world.actor(turret.id).flags() & 1024) != 0, "targeting does not clear the allied flag");
    }

    private static void depthBands(SceneContent content) throws Exception {
        for (var expected : Map.of(0, MECHA_0, 8, MECHA_0, 9, MECHA_1, 18, MECHA_1, 19, MECHA_2, 100, MECHA_2)
                .entrySet()) {
            var scenario = spawnAlly(content, "Pickup/Capsule/Mecha Knight Kit", expected.getKey());
            check(
                    scenario.ally.config.name().equals(expected.getValue()),
                    "Mecha Knight depth " + expected.getKey() + " selects " + expected.getValue());
            checkAllied(scenario, "Mecha Knight Kit depth " + expected.getKey());
        }
        for (var expected : Map.of(0, CUBE_0, 8, CUBE_0, 9, CUBE_1, 18, CUBE_1, 19, CUBE_2, 100, CUBE_2)
                .entrySet()) {
            var scenario = spawnAlly(content, "Pickup/Capsule/Ocarina of Slime", expected.getKey());
            check(
                    scenario.ally.config.name().equals(expected.getValue()),
                    "Companion Cube depth " + expected.getKey() + " selects " + expected.getValue());
            checkAllied(scenario, "Companion Cube depth " + expected.getKey());
        }
        var turret = spawnAlly(content, "Pickup/Capsule/Auto Turret Kit", 100);
        check(turret.ally.config.name().equals(TURRET), "Auto Turret Kit keeps its only depth band");
    }

    private static void safeDeathActions(SceneContent content) throws Exception {
        for (String item : List.of("Pickup/Capsule/Mecha Knight Kit", "Pickup/Capsule/Ocarina of Slime")) {
            var scenario = spawnAlly(content, item, 0);
            check(
                    scenario.ally.spec.text("death-action", "").contains("\"kind\":\"UNSUPPORTED\""),
                    item + " carries an authored death graph with unsupported nested children");
            var fired = new ArrayList<FireCatalog.Action>();
            var results = new ArrayList<Boolean>();
            scenario.world.attacks((actor, action) -> {
                fired.add(action);
                results.add(scenario.weapons.fire(action, actor, STAMP + 20));
            });
            float before = scenario.ally.health;
            scenario.world.damage(
                    damageRegion(before + 100f, 4, 2f),
                    scenario.ally.x,
                    scenario.ally.y,
                    0,
                    STAMP + 20,
                    PLAYER_ID + 1000);
            check(
                    scenario.ally.destroyed != Integer.MAX_VALUE && scenario.ally.health == 0,
                    item + " ally dies from hostile-mask damage");
            check(!fired.isEmpty(), item + " executes its authored death graph on death");
            check(
                    scenario.weapons.actors().isEmpty()
                            && scenario.weapons.effects().isEmpty(),
                    item + " unsupported death children invent no live actors or effects");
        }
    }

    private static void safeUnsupportedChild() {
        var unsupported = new FireCatalog.Action(
                FireCatalog.Kind.UNSUPPORTED,
                null,
                null,
                "Source",
                "",
                "",
                0,
                0,
                0,
                0,
                false,
                0,
                0,
                0,
                0,
                false,
                List.of(),
                "com.threerings.tudey.config.ActionConfig$ExpressionSwitch");
        var status = new FireCatalog.Action(
                FireCatalog.Kind.APPLY_STATUS,
                null,
                null,
                "Activator",
                "",
                "",
                0,
                0,
                0,
                0,
                false,
                0,
                0,
                0,
                0,
                false,
                List.of(),
                "");
        var compound = new FireCatalog.Action(
                FireCatalog.Kind.COMPOUND,
                null,
                null,
                "",
                "",
                "",
                0,
                0,
                0,
                0,
                false,
                0,
                0,
                0,
                0,
                false,
                List.of(status, unsupported),
                "");
        check(
                !SceneWeapons.usable(compound),
                "a capsule compound with an unsupported child is refused before animation or consumption");
    }

    private static AllyWorld spawnAlly(SceneContent content, String item, int depth) throws Exception {
        var action = itemAction(content, item);
        var terrain = SceneWeaponsTest.openTerrain();
        var world = new SceneEntities(content.withEntries(List.of()), terrain);
        world.world(LootCatalog.empty(), depth, 1f);
        var weapons = new SceneWeapons(terrain);
        weapons.targets(world);
        var player = player(STAMP, 5.5f, -12.5f);
        check(weapons.fire(action, player, STAMP), item + " executes at depth " + depth);
        var spawned = world.entityValues().stream()
                .filter(e -> e.kind.equals("Monster"))
                .toList();
        check(spawned.size() == 1, item + " activates exactly one monster at depth " + depth);
        return new AllyWorld(world, weapons, player, spawned.getFirst());
    }

    private static SceneContent.Entry monster(String key, float x, float y, int damageMask, boolean allied) {
        return monster(key, x, y, damageMask, allied, .3f);
    }

    private static SceneContent.Entry monster(
            String key, float x, float y, int damageMask, boolean allied, float radius) {
        var fields = new LinkedHashMap<String, String>();
        fields.put("native-type", "com.threerings.projectx.dungeon.data.actor.Monster");
        fields.put("kind", "Monster");
        fields.put("config", allied ? "Fixture/Ally" : "Fixture/Hostile");
        fields.put("health", "1000");
        fields.put("radius", Float.toString(radius));
        fields.put("damage-mask", Integer.toString(damageMask));
        fields.put("collision-flags", "8");
        fields.put("speed", "0");
        fields.put("activation-time", "0");
        fields.put("tags", allied ? "party_member" : "");
        fields.put("source-shape", shapeJson(radius));
        return new SceneContent.Entry(key, x, y, 0, new SceneContent.Spec(fields));
    }

    private static String shapeJson(float radius) {
        try {
            return FireCatalog.modelJson(new StarterCatalog.Model(
                    "shape",
                    Map.of(
                            "value",
                            new FireCatalog.DataValue(
                                    "com.threerings.tudey.shape.config.ShapeConfig$Circle",
                                    Map.of("radius", radius)))));
        } catch (java.io.IOException invalid) {
            throw new IllegalStateException(invalid);
        }
    }

    private static StarterCatalog.Model damageRegion(float amount, int flags, float radius) {
        var damage = new FireCatalog.DataValue(
                "com.threerings.projectx.dungeon.config.DamageConfig$Normal",
                new LinkedHashMap<>(
                        Map.of("flags", flags, "amount", amount, "shouldReact", false, "majorReact", false)));
        var shape = new FireCatalog.DataValue(
                "com.threerings.tudey.shape.config.ShapeConfig$Circle", Map.of("radius", radius));
        return new StarterCatalog.Model("DamageRegionFromPoint", Map.of("damage", damage, "shape", shape));
    }

    private static int id(SceneEntities world, String key) {
        return world.entityValues().stream()
                .filter(e -> e.binding.key().equals(key))
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing scene entry " + key))
                .id;
    }

    private static List<ActorState> projectiles(SceneWeapons weapons) {
        return weapons.actors().stream()
                .filter(actor -> actor.projectile() != null)
                .toList();
    }

    private static boolean playerDamaged(SceneContent content, List<SceneEntities.PlayerHit> hits) {
        int mask =
                Math.round(content.stats().getOrDefault("player.damage-mask", SceneContent.DEFAULT_PLAYER_DAMAGE_MASK));
        for (var hit : hits) {
            Object accepted = SceneDamage.prune(hit.damage(), mask);
            if (SceneDamage.amount(accepted, content, new SceneContent.Spec(Map.of()), hit.multiplier()) > 0f)
                return true;
        }
        return false;
    }

    private static ActorState player(int stamp, float x, float y) {
        return new ActorState(
                PLAYER_ID,
                1001,
                "Fixture",
                0,
                stamp,
                x,
                y,
                0,
                0,
                0,
                0,
                stamp,
                new StarterCatalog.Model("Character/PC/Default", Map.of()),
                false);
    }

    private static final class AllyWorld {
        final SceneEntities world;
        final SceneWeapons weapons;
        final ActorState player;
        final SceneEntity ally;

        AllyWorld(SceneEntities world, SceneWeapons weapons, ActorState player, SceneEntity ally) {
            this.world = world;
            this.weapons = weapons;
            this.player = player;
            this.ally = ally;
        }
    }
}
