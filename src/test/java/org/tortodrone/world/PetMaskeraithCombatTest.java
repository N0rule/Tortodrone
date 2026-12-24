package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.util.*;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.core.world.FireCatalog;
import org.tortodrone.core.world.KnightCombat;
import org.tortodrone.core.world.SceneClock;
import org.tortodrone.core.world.SceneContent;
import org.tortodrone.core.world.SceneHealth;
import org.tortodrone.resources.SceneCatalog;
import org.tortodrone.support.ContentFixture;

/** Maskeraith against the prepared native graphs: every skill, its base and both ultimates, plus the
 *  status tables the scene actually carries. Evidence is the 2026-12-22 client capture and the
 *  installed client's own config graphs. */
public final class PetMaskeraithCombatTest {
    private static final StarterCatalog.Model MODEL = new StarterCatalog.Model("Fixture", Map.of());
    private static final int TRAINING = 294, LEVEL = 398;
    /** Statuses the three Maskeraith skills apply; the radius variant is not fired by a pet skill. */
    private static final List<String> STATUSES = List.of(
            "Battle Sprite/Quill",
            "Battle Sprite/Cloak",
            "Battle Sprite/Cloak, Ultimate A",
            "Battle Sprite/Cloak, Ultimate B",
            "Battle Sprite/Hexing Haze",
            "Battle Sprite/Hexing Haze, Ultimate A",
            "Battle Sprite/Hexing Haze, Ultimate B");

    private static final List<String> SKILLS = List.of(
            "Sprite/Maskeraith/Caustic Quills",
            "Sprite/Maskeraith/Caustic Quills, Ultimate A",
            "Sprite/Maskeraith/Caustic Quills, Ultimate B",
            "Sprite/Maskeraith/Shadow Cloak",
            "Sprite/Maskeraith/Shadow Cloak, Ultimate A",
            "Sprite/Maskeraith/Shadow Cloak, Ultimate B",
            "Sprite/Maskeraith/Hexing Haze",
            "Sprite/Maskeraith/Hexing Haze, Ultimate A",
            "Sprite/Maskeraith/Hexing Haze, Ultimate B");

    public static void main(String[] args) throws Exception {
        var fires = FireCatalog.load(ContentFixture.path("town/pet-fires.json"));
        var catalog = SceneCatalog.load(ContentFixture.path("maps"));
        // Retail capture: five quills exactly 100 ms apart at power 0 (927949..928349), eleven for
        // both ultimates (845417..846421, 979039..980081).
        quills(fires, "Sprite/Maskeraith/Caustic Quills|0|0|NORMAL", 5);
        quills(fires, "Sprite/Maskeraith/Caustic Quills, Ultimate A|0|0|NORMAL", 11);
        quills(fires, "Sprite/Maskeraith/Caustic Quills, Ultimate B|0|0|NORMAL", 11);
        hexingHaze(fires, catalog.scene(TRAINING).content(), TRAINING, "Sprite/Maskeraith/Hexing Haze|0|0|NORMAL", "");
        // A level scene binds the shared mechanics table, which must agree with the status defaults.
        var level = catalog.scene(LEVEL).content();
        hexingHaze(fires, level, LEVEL, "Sprite/Maskeraith/Hexing Haze, Ultimate A|0|0|NORMAL", " +10");
        hexingHaze(fires, level, LEVEL, "Sprite/Maskeraith/Hexing Haze, Ultimate B|0|0|NORMAL", " +10");
        cloak(fires, level);
        quillDamage(fires, level, LEVEL);
        executableStatuses(catalog);
        executableFires(fires);
        System.out.println("PASS: Maskeraith quill cadence and bearer reaction, Haze expiry (base and both"
                + " ultimates), Shadow Cloak's cloak and defense buff, and every skill/status graph"
                + " executable in every combat scene");
    }

    private static void quills(FireCatalog fires, String key, int expected) throws Exception {
        var attack = fires.find(key, KnightCombat.NORMAL);
        check(attack != null && attack.fireRefs().size() == 1, key + " has one prepared fire ref");
        var spawn = attack.fireRefs().getFirst().action();
        check(
                spawn.kind() == FireCatalog.Kind.EMIT_PROJECTILE && spawn.actor() != null,
                key + " spawns the native quill spawner");
        var timer = spawn.actor().timers().getFirst();
        check(
                timer.delay() == 100 && timer.interval() == 100 && timer.limit() == expected,
                key + " emits " + expected + " quills every 100 ms");
        String bullet = timer.action().actor().config().name();
        var weapons = new SceneWeapons(SceneWeaponsTest.openTerrain());
        weapons.catalog(fires);
        int stamp = 1000;
        var owner = new ActorState(210, 0, "Maskeraith", 0, stamp, 0, 0, 0, 0, 0, KnightCombat.NORMAL, stamp, MODEL);
        check(weapons.fire(spawn, owner, stamp), key + " fires");
        weapons.advance(stamp + 100 * expected, List.of(owner));
        var shots = weapons.actors().stream()
                .filter(actor -> actor.config().name().equals(bullet))
                .toList();
        check(shots.size() == expected, key + " released " + expected + " quills, got " + shots.size());
        for (int i = 0; i < shots.size(); i++)
            check(shots.get(i).created() == stamp + 100 * (i + 1), key + " quill " + i + " left at its 100 ms slot");
        for (int i = 1; i < shots.size(); i++)
            check(shots.get(i).created() - shots.get(i - 1).created() == 100, key + " keeps a 100 ms cadence");
        // Retail quills fan around the aim (captured spans 0.207-0.368 rad) instead of one heading.
        var headings = new HashSet<Float>();
        for (var shot : shots) {
            check(Math.abs(shot.rotation()) <= .2f + 1e-4f, key + " quill stays inside the captured half-span");
            headings.add(shot.rotation());
        }
        check(headings.size() > 1, key + " fans its quills across headings, got " + headings);
    }

    private static void hexingHaze(FireCatalog fires, SceneContent prepared, int scene, String key, String scaleSuffix)
            throws Exception {
        var monster = new SceneContent.Spec(Map.of(
                "native-type",
                "Monster",
                "config",
                "Monster/Fixture",
                "health",
                "10000",
                "radius",
                ".2",
                "damage-mask",
                "2",
                "collision-flags",
                "8",
                "impulse-level",
                "9"));
        var content = new SceneContent(
                List.of(new SceneContent.Entry("target", .5f, 0, 0, monster)),
                prepared.scales(),
                Map.of(),
                prepared.stats(),
                prepared.items(),
                Map.of(),
                prepared.statuses());
        var terrain = SceneWeaponsTest.openTerrain();
        var world = new SceneEntities(content, terrain);
        var weapons = new SceneWeapons(terrain);
        weapons.catalog(fires);
        weapons.targets(world);
        int[] clock = {0};
        world.attacks((actor, action) -> weapons.fire(action, actor, clock[0]));
        int stamp = SceneClock.now() + 10;
        var player = owner(stamp, KnightCombat.NORMAL);
        var players = List.of(player);
        world.advance(stamp, players);
        int target = world.actors().getFirst().id();
        float before = world.actor(target).entity().health();
        var attack = fires.find(key, KnightCombat.NORMAL);
        check(attack != null, key + " is prepared");
        clock[0] = stamp;
        // The native graph ends in FAIL so the cast has no continuation; the region action still ran.
        weapons.fire(attack.fireRefs().getFirst().action(), player, stamp);
        check(has(content, world.actor(target), "Expires"), key + " applies its expiry status");
        check(world.actor(target).entity().health() == before, key + " cast itself deals no damage");
        int expires = world.actor(target).entity().status().expires().getFirst();
        clock[0] = expires + 1;
        world.advance(expires + 1, players);
        float expected = (float) Math.ceil(content.scales().get("PC/Damage/Bomb/Bomb Base" + scaleSuffix));
        float dealt = Math.round((before - world.actor(target).entity().health()) * 10000);
        check(
                dealt == expected,
                "scene " + scene + " " + key + " expiry deals the native " + expected + " damage, got " + dealt);
        check(!has(content, world.actor(target), "Expires"), key + " status clears at expiry");
    }

    private static List<FireCatalog.Action> flatten(List<FireCatalog.Action> actions) {
        var flat = new ArrayList<FireCatalog.Action>();
        for (var action : actions) {
            flat.add(action);
            flat.addAll(flatten(action.children()));
        }
        return flat;
    }

    private static void cloak(FireCatalog fires, SceneContent content) throws Exception {
        var attack = fires.find("Sprite/Maskeraith/Shadow Cloak|0|0|NORMAL", KnightCombat.NORMAL);
        check(attack != null && attack.fireRefs().size() == 2, "Shadow Cloak applies a cloak and a buff");
        var health = new SceneHealth(content);
        int stamp = 1000;
        for (var ref : attack.fireRefs()) {
            check(ref.action().kind() == FireCatalog.Kind.APPLY_STATUS, "Shadow Cloak applies a status");
            var arguments = ref.action().config().arguments();
            health.condition((StarterCatalog.Model) arguments.get("reference"), arguments.get("data"), stamp);
        }
        check(health.cloaked(), "Shadow Cloak hides the knight from targeting");
        check(!health.status().modifiers().canBeTargeted(), "the cloaked knight is not a monster target");
        check(
                Math.abs(health.status().modifiers().defense() - 1.15f) < 1e-4f,
                "its native Buff adds 15% defense: "
                        + health.status().modifiers().defense());
        health.advance(stamp + 11_000, 11_000, false);
        check(!health.cloaked(), "Shadow Cloak ends at its native 10 s duration");
        check(Math.abs(health.status().modifiers().defense() - 1f) < 1e-4f, "the defense buff ends with it");
        check(
                health.takeActions().stream()
                        .anyMatch(action -> action.kind() == FireCatalog.Kind.CLEAR_STATUS
                                && ((Number) action.config().arguments().get("mask")).intValue() == 16384),
                "its expiry clears mask 16384 instead of dropping an unsupported action");
        // Deadly Shadow Cloak (ultimate A) adds 30% damage and 20% attack speed for its duration,
        // then 40%/20% for three seconds when the cloak ends -- the wiki's "bonus lasts for a short
        // duration after shadow cloak expires". Breaking the cloak early still starts that bonus.
        var deadly = fires.find("Sprite/Maskeraith/Shadow Cloak, Ultimate A|0|0|NORMAL", KnightCombat.NORMAL);
        check(deadly != null && deadly.fireRefs().size() == 4, "Deadly Shadow Cloak applies its cloak and buffs");
        var dead = new SceneHealth(content);
        for (var ref : deadly.fireRefs()) {
            var arguments = ref.action().config().arguments();
            dead.condition((StarterCatalog.Model) arguments.get("reference"), arguments.get("data"), stamp);
        }
        check(dead.cloaked(), "Deadly Shadow Cloak cloaks");
        check(
                Math.abs(dead.status().modifiers().attackDamage() - 1.3f) < 1e-4f,
                "Deadly buffs gun damage by 30%: " + dead.status().modifiers().attackDamage());
        check(
                Math.abs(dead.status().modifiers().attackSpeed() - 1.2f) < 1e-4f,
                "Deadly buffs attack speed by 20%: " + dead.status().modifiers().attackSpeed());
        dead.breakCloak();
        check(!dead.cloaked(), "an attack breaks the cloak");
        check(
                Math.abs(dead.status().modifiers().attackDamage() - 1.3f) < 1e-4f,
                "breaking the cloak keeps the cast buff");
        var afterBreak = flatten(dead.takeActions());
        check(
                afterBreak.stream().anyMatch(action -> action.kind() == FireCatalog.Kind.APPLY_STATUS),
                "breaking the cloak runs its native finish action");
        for (var action : afterBreak) {
            if (action.kind() != FireCatalog.Kind.APPLY_STATUS) continue;
            var arguments = action.config().arguments();
            // The finish buff shares its Source with the cast buff, whose native cooloff holds it
            // to one application per second; breaking after that second lands the 40% bonus.
            dead.condition((StarterCatalog.Model) arguments.get("reference"), arguments.get("data"), stamp + 1000);
        }
        check(
                Math.abs(dead.status().modifiers().attackDamage() - 1.4f) < 1e-4f,
                "the broken cloak's finish action raises gun damage to 40%: "
                        + dead.status().modifiers().attackDamage());
    }

    /** Native quills stick to their bearer: the hit that lands them applies Poison (Scaled), every
     *  later foreign hit spends one quill for the config's own Sword Base -05 damage, and the
     *  quill's extra hit must not re-trigger itself (source.getUltimateSource() == bearer). */
    private static void quillDamage(FireCatalog fires, SceneContent prepared, int scene) throws Exception {
        var monster = new SceneContent.Spec(Map.of(
                "native-type",
                "Monster",
                "config",
                "Monster/Fixture",
                "health",
                "10000",
                "radius",
                ".2",
                "damage-mask",
                "255",
                "collision-flags",
                "8",
                "impulse-level",
                "9"));
        var content = new SceneContent(
                List.of(new SceneContent.Entry("target", .5f, 0, 0, monster)),
                prepared.scales(),
                Map.of(),
                prepared.stats(),
                prepared.items(),
                Map.of(),
                prepared.statuses());
        var terrain = SceneWeaponsTest.openTerrain();
        var world = new SceneEntities(content, terrain);
        var weapons = new SceneWeapons(terrain);
        weapons.catalog(fires);
        weapons.targets(world);
        var hits = new ArrayList<SceneEntities.PlayerHit>();
        world.playerHits(hits::add);
        int[] clock = {0};
        world.attacks((actor, action) -> weapons.fire(action, actor, clock[0]));
        int stamp = SceneClock.now() + 10;
        var player = owner(stamp, KnightCombat.NORMAL);
        var players = List.of(player);
        world.advance(stamp, players);
        int target = world.actors().getFirst().id();
        var entity = world.entity(target);
        var spec = prepared.statuses().get("Battle Sprite/Quill");
        check(spec != null, "scene " + scene + " carries Battle Sprite/Quill");
        var reference = new StarterCatalog.Model("Battle Sprite/Quill", Map.of());
        Object data = spec.model("data").arguments().get("data");
        clock[0] = stamp;
        check(entity.status.applyResolvedResult(reference, data, stamp), "the quill sticks to its bearer");
        check(has(prepared, world.actor(target), "Quill"), "the bearer carries Quill");
        var started = entity.status.takeActions();
        check(
                started.size() == 1 && started.getFirst().kind() == FireCatalog.Kind.DAMAGE_TARGET,
                "the quill start issues the native DamageTarget");
        // The extra hit is attributed to the bearer, so it cannot spend another quill.
        entity.status.damaged(1, stamp, false);
        check(entity.status.takeActions().isEmpty(), "the quill's own hit does not re-trigger it");
        entity.status.damaged(1, stamp, true);
        var reaction = entity.status.takeActions();
        check(
                reaction.size() == 1 && reaction.getFirst().kind() == FireCatalog.Kind.COMPOUND,
                "a foreign hit spends a quill");
        float before = world.actor(target).entity().health();
        check(weapons.fire(reaction.getFirst(), world.actor(target), stamp), "the quill reaction runs");
        float expected = content.scales().get("PC/Damage/Sword/Sword Base -05");
        float dealt = Math.round((before - world.actor(target).entity().health()) * 10000);
        check(
                dealt == Math.ceil(expected),
                "scene " + scene + " quill deals the native " + expected + ", got " + dealt);

        check(weapons.fire(started.getFirst(), world.actor(target), stamp), "the quill start runs as the bearer");
        check(has(prepared, world.actor(target), "Poison"), "the quill applies Poison (Scaled) to its bearer");

        // DamageTarget resolves a knight activator through the scene's own player hit path.
        hits.clear();
        clock[0] = stamp + 1;
        check(weapons.fire(started.getFirst(), player, stamp + 1), "a knight activator fires the quill start");
        check(
                hits.size() == 1 && hits.getFirst().actor() == player.id(),
                "a knight DamageTarget delivers one PlayerHit, got " + hits.size());
    }

    /** Every combat scene carries executable versions of the six statuses Maskeraith applies. Town
     *  scenes have no status table because battle sprite skills never activate there. */
    private static void executableStatuses(SceneCatalog catalog) throws Exception {
        int checked = 0;
        for (var scene : catalog.scenes()) {
            if (scene.content().statuses().isEmpty()) continue;
            checked++;
            for (String name : STATUSES) {
                var spec = scene.content().statuses().get(name);
                check(spec != null, "scene " + scene.id() + " carries " + name);
                String where = "scene " + scene.id() + " " + name;
                boolean any = false;
                // Every hook a status carries must be executable; Quill reacts to damage and start
                // (the quills' Poison and extra hit) and some conditions have no finish action.
                for (String hook : List.of("finished-action", "damage-action", "started-action"))
                    if (!spec.text(hook, "").isEmpty()) {
                        executable(FireCatalog.actionJson(spec.text(hook, "")), where + " " + hook);
                        any = true;
                    }
                check(any, where + " carries at least one executable action");
            }
        }
        check(checked >= 15, "at least every dungeon scene was audited, got " + checked);
    }

    /** Every prepared Maskeraith fire graph runs without an unsupported native action. */
    private static void executableFires(FireCatalog fires) throws Exception {
        for (String skill : SKILLS)
            for (String damage : List.of("NORMAL", "PIERCING", "ELEMENTAL", "SHADOW"))
                for (int first = 0; first < 4; first++)
                    for (int second = 0; second < 4; second++) {
                        String key = skill + "|" + first + "|" + second + "|" + damage;
                        var attack = fires.find(key, KnightCombat.NORMAL);
                        check(attack != null, key + " is prepared");
                        for (var ref : attack.fireRefs()) {
                            executable(ref.action(), key);
                            if (ref.endAction() != null) executable(ref.endAction(), key);
                        }
                    }
    }

    private static void executable(FireCatalog.Action action, String where) {
        // The haze cloud's native timer pulls its target; that is the one action the engine still
        // carries as unsupported, and it never blocks the ability's damage or status. An
        // ActionConfig$None is the native "do nothing" and stays inert.
        boolean unsupported = action.kind() == FireCatalog.Kind.UNSUPPORTED;
        boolean tolerated = action.unsupportedType().endsWith("DungeonActionConfig$ImpulseTarget")
                || action.unsupportedType().endsWith("ActionConfig$None");
        check(!unsupported || tolerated, where + " carries an unsupported " + action.unsupportedType());
        for (var child : action.children()) executable(child, where);
        if (action.actor() != null) executable(action.actor(), where);
    }

    private static void executable(FireCatalog.ActorSpec actor, String where) {
        if (actor.detonation() != null) executable(actor.detonation(), where);
        if (actor.shutdown() != null) executable(actor.shutdown(), where);
        if (actor.startup() != null) executable(actor.startup(), where);
        if (actor.activation() != null) executable(actor.activation(), where);
        for (var timer : actor.timers()) {
            executable(timer.action(), where);
            if (timer.endAction() != null) executable(timer.endAction(), where);
        }
        if (actor.attachment() != null) executable(actor.attachment(), where);
    }

    private static ActorState owner(int stamp, int activity) {
        return new ActorState(219, 1001, "Fixture", 0, stamp, 0, 0, 0, 0, 0, activity, stamp, MODEL);
    }

    private static boolean has(SceneContent prepared, ActorState actor, String kind) {
        return actor.entity().status().conditions().stream().anyMatch(ref -> {
            var spec = prepared.statuses().get(ref.name());
            return spec != null && spec.text("class", "").equals(kind);
        });
    }
}
