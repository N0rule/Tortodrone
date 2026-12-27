package org.tortodrone.world;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.tortodrone.account.AccountStore;
import org.tortodrone.core.Json;
import org.tortodrone.core.character.WorldProfile;
import org.tortodrone.core.world.SceneClock;
import org.tortodrone.core.world.SceneContent;
import org.tortodrone.core.world.SceneHealth;
import org.tortodrone.server.Server;

/**
 * In-process fixture server for the {@code gftest} graphical scenario.
 *
 * <p>The disposable server stays the real {@link Server}; this class only adds a loopback control
 * channel the client probe uses to observe authoritative state and to apply the harness
 * shortcuts (spawn, teleport, heal, cleanup). It is compiled into the scratch
 * sandbox and never shipped. Commands are one JSON object per line, replies are one JSON object
 * per line; only numbers, strings, booleans and their containers cross the channel.
 */
public final class GfTestServer {
    private static final String USER = "LanPlayer", KNIGHT = "Town-Knight";

    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("Usage: GfTestServer data-directory control-file");
        Path data = Path.of(args[0]).toAbsolutePath().normalize();
        Path control = Path.of(args[1]).toAbsolutePath().normalize();
        Thread server = new Thread(() -> Server.main(new String[] {"--nogui", "--skip-client-assets"}), "gf-server");
        server.setDaemon(false);
        server.start();
        Path publicKey = data.resolve("keys/public.txt");
        long deadline = System.nanoTime() + 180_000_000_000L;
        while (!Files.isRegularFile(publicKey) && System.nanoTime() < deadline) Thread.sleep(50);
        if (!Files.isRegularFile(publicKey))
            throw new IllegalStateException("Disposable server never generated its key");
        SceneRegistry.system(); // installs and proves the live world is ready
        try (var socket = new ServerSocket(0, 16, InetAddress.getLoopbackAddress())) {
            Files.writeString(control, Integer.toString(socket.getLocalPort()));
            System.out.println("GFTEST: fixture control on 127.0.0.1:" + socket.getLocalPort());
            while (true) {
                try (var client = socket.accept();
                        var in = new BufferedReader(
                                new InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8));
                        var out = new BufferedWriter(
                                new OutputStreamWriter(client.getOutputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = in.readLine()) != null) {
                        String reply;
                        try {
                            reply = handle(line, data);
                        } catch (RuntimeException | IOException failure) {
                            reply = error(failure);
                        }
                        out.write(reply);
                        out.write('\n');
                        out.flush();
                    }
                }
            }
        }
    }

    private static String handle(String line, Path data) throws Exception {
        var request = map(Json.parse(line), "request");
        String command = String.valueOf(request.getOrDefault("cmd", ""));
        return switch (command) {
            case "status" -> ok("statuses", statuses());
            case "scene" -> scene(request);
            case "snapshot" -> snapshot(request);
            case "stations" -> stations(request);
            case "spawn" -> spawn(request);
            case "clear" -> clear(request);
            case "teleport" -> teleport(request);
            case "prompt" -> prompt(request);
            case "heal" -> heal(request);
            case "wound" -> wound(request);
            case "apply-status" -> status(request);
            case "impulse" -> impulse(request);
            case "pet" -> pet(request);
            case "goods" -> goods(request, data);
            case "profile" -> profile(data);
            case "stop" -> {
                System.out.println("GFTEST: fixture stop requested");
                Runtime.getRuntime().halt(0);
                yield ok();
            }
            default -> text("\"ok\":false,\"error\":\"unknown command\"");
        };
    }

    private static String scene(Map<String, Object> request) throws Exception {
        int id = integer(request, "id", 0);
        var instance = id > 0 ? SceneRegistry.system().active(id) : null;
        if (instance == null) return text("\"ok\":true,\"scene\":0");
        return text("\"ok\":true,\"scene\":" + id + ",\"oid\":" + instance.oid() + ",\"players\":"
                + instance.simulation().playerCount() + ",\"tick\":"
                + instance.simulation().tickCount());
    }

    private static String snapshot(Map<String, Object> request) throws Exception {
        var instance = active(integer(request, "id", 1500));
        if (instance == null) return text("\"ok\":true,\"scene\":0,\"actors\":[],\"players\":[]");
        // The reply reads live entity fields, so it takes the tick's monitor like the mutations do.
        synchronized (instance.simulation()) {
            return snapshot(instance);
        }
    }

    private static String snapshot(SceneRegistry.Instance instance) throws Exception {
        var snapshot = instance.simulation().snapshot();
        var actors = new ArrayList<Map<String, Object>>();
        for (var actor : snapshot.actors()) {
            var a = new LinkedHashMap<String, Object>();
            a.put("id", actor.id());
            a.put("client", actor.clientOid());
            a.put("name", actor.name());
            a.put("x", actor.x());
            a.put("y", actor.y());
            a.put("activity", actor.activity());
            a.put("player", actor.player());
            a.put("config", actor.config() == null ? "" : actor.config().name());
            var entity = actor.entity();
            if (entity != null) {
                a.put("kind", entity.kind());
                a.put("health", entity.health());
                a.put("destroyed", entity.destroyed());
                var conditions = new ArrayList<String>();
                for (var condition : entity.status().conditions()) conditions.add(condition.name());
                a.put("status", conditions);
            }
            if (actor.projectile() != null) a.put("projectile", true);
            var health = snapshot.health(actor.id());
            if (health != null) {
                a.put("hp", health.current());
                a.put("maxHp", health.maximum());
            }
            actors.add(a);
        }
        var players = new ArrayList<Map<String, Object>>();
        for (var actor : snapshot.players()) {
            SceneHealth.State health = snapshot.health(actor.id());
            var p = new LinkedHashMap<String, Object>();
            p.put("id", actor.id());
            p.put("name", actor.name());
            p.put("activity", actor.activity());
            p.put("hp", health == null ? 0 : health.current());
            p.put("maxHp", health == null ? 0 : health.maximum());
            p.put("x", actor.x());
            p.put("y", actor.y());
            p.put("rotation", actor.rotation());
            var member = instance.simulation().members.get(actor.id());
            if (member != null) {
                p.put("flags", member.movement.inputFlags());
                p.put("petSkill", member.pet.skill);
                p.put("petLastInput", member.pet.lastInput);
                p.put("shield", member.pet.shield);
                p.put("shieldMax", member.pet.shieldMaximum);
                var conditions = new ArrayList<String>();
                for (var condition : member.status().conditions()) conditions.add(condition.name());
                p.put("status", conditions);
            }
            players.add(p);
        }
        var out = new LinkedHashMap<String, Object>();
        out.put("ok", true);
        out.put("scene", instance.map().id());
        out.put("tick", snapshot.timestamp());
        out.put("actors", actors);
        out.put("players", players);
        return Json.stringify(out);
    }

    private static String stations(Map<String, Object> request) throws Exception {
        // Read the catalogue map, not a live instance: the probe asks before the test scene starts.
        var map = SceneRegistry.system().catalog().scene(integer(request, "id", 1500));
        if (map == null) return text("\"ok\":true,\"stations\":[]");
        var stations = new ArrayList<Map<String, Object>>();
        for (var entry : map.content().entries()) {
            String kind = entry.spec().text("town-kind", "");
            if (kind.isEmpty()) continue;
            var s = new LinkedHashMap<String, Object>();
            s.put("key", entry.key());
            s.put("kind", kind);
            s.put("config", entry.spec().text("config", ""));
            s.put("name", entry.spec().text("name", ""));
            s.put("title", entry.spec().text("title", ""));
            s.put("x", entry.x());
            s.put("y", entry.y());
            s.put("rotation", entry.rotation());
            stations.add(s);
        }
        return ok("stations", stations);
    }

    private static String spawn(Map<String, Object> request) throws Exception {
        var instance = active(integer(request, "id", 1500));
        if (instance == null) return text("\"ok\":false,\"error\":\"scene is not active\"");
        String reference = String.valueOf(request.getOrDefault("ref", ""));
        int count = integer(request, "count", 1);
        float x = number(request, "x", 0f);
        float y = number(request, "y", 0f);
        float rotation = number(request, "rotation", 0f);
        float radius = number(request, "radius", 0f);
        float health = number(request, "health", 0f);
        boolean passive = Boolean.TRUE.equals(request.get("passive"));
        var simulation = instance.simulation();
        var type = instance.map().monsters().resolveSpawnable(reference);
        var fields = new TreeMap<String, String>(instance.map().monsters().fields(type));
        // A map placement inherits the native pursuit fields from its scene actor; a catalogue
        // type alone only carries the attack graph. An administrative fixture spawn has no
        // placement, so the harness supplies the few engine fields that decide pursuit and the
        // attack beat. A passive target (the weapon dummy) keeps its distance at zero, which the
        // engine already treats as "never acquire". Only the disposable test scene sees this.
        fields.put("acquire-distance", passive ? "0" : "12");
        fields.putIfAbsent("acquisition-interval", "0");
        // A turret has no walk speed, so a case may ask for a longer standoff to keep the
        // monster outside its own projectile blast.
        fields.put("attack-distance", Float.toString(number(request, "attack-distance", 1.6f)));
        fields.putIfAbsent("attack-interval", "2500");
        fields.putIfAbsent("turn-rate", "3600");
        if (health > 0) fields.put("health", Float.toString(health));
        // The mask probe needs two bodies that differ only in the authored damage mask.
        if (request.get("damage-mask") instanceof Number mask)
            fields.put("damage-mask", Integer.toString(mask.intValue()));
        // A placement also names the attack beat it starts with. The stock default is the first
        // authored slot; a case may name another one exactly like a map placement would.
        fields.put("attack", Integer.toString(integer(request, "attack", 0)));
        var spec = new SceneContent.Spec(fields);
        var added = new ArrayList<Integer>();
        // The live tick owns the simulation monitor, so a fixture mutation from this control thread
        // takes the same lock. Without it the tick can observe a half-applied change (an entity
        // whose impulse was already cleared by a despawn) and stop the scene for every player.
        synchronized (simulation) {
            int stamp = SceneClock.now();
            for (int index = 0; index < count; index++) {
                float angle = (float) (Math.PI * 2 * index / count);
                float px = x + (count == 1 ? 0 : radius * (float) Math.cos(angle));
                float py = y + (count == 1 ? 0 : radius * (float) Math.sin(angle));
                if (!simulation.placement(px, py))
                    return text("\"ok\":false,\"error\":\"spawn position is not walkable\"");
                var binding =
                        new SceneContent.Entry("admin:" + simulation.entities.nextEntityId(), px, py, rotation, spec);
                var entity = simulation.entities.spawn(binding, spec, null, stamp);
                entity.monsterType = type.id();
                added.add(entity.id);
            }
        }
        var out = new LinkedHashMap<String, Object>();
        out.put("ok", true);
        out.put("ids", added);
        return Json.stringify(out);
    }

    private static String clear(Map<String, Object> request) throws Exception {
        var instance = active(integer(request, "id", 1500));
        if (instance == null) return text("\"ok\":false,\"error\":\"scene is not active\"");
        int removed = 0;
        var simulation = instance.simulation();
        synchronized (simulation) {
            for (var entity : List.copyOf(simulation.entities.entityValues()))
                if (entity.kind.equals("Monster") || entity.kind.equals("Bomb") || entity.kind.equals("Bullet")) {
                    simulation.entities.despawn(entity);
                    removed++;
                }
        }
        return text("\"ok\":true,\"removed\":" + removed);
    }

    private static String teleport(Map<String, Object> request) throws Exception {
        var instance = active(integer(request, "id", 1500));
        if (instance == null) return text("\"ok\":false,\"error\":\"scene is not active\"");
        synchronized (instance.simulation()) {
            int world = integer(request, "world", 0);
            var member = instance.simulation().members.get(world);
            if (member == null) return text("\"ok\":false,\"error\":\"no such player\"");
            float toX = number(request, "x", 0f), toY = number(request, "y", 0f);
            boolean moved = member.teleport(toX, toY, number(request, "rotation", 0f));
            if (!moved) return text("\"ok\":false,\"error\":\"" + refusal(member, toX, toY) + "\"");
        }
        return text("\"ok\":true");
    }

    /** Why the membership refused a warp, for harness diagnostics only. */
    private static String refusal(SceneMembership member, float x, float y) {
        if (!member.entered) return "scene not entered";
        if (!member.portalOpen()) return "portal not open";
        if (member.lift != 0) return "carrying an object";
        if (member.loadout.busy()) return "loadout busy";
        if (!member.health.alive()) return "knight is dead";
        int ignore = member.appearance.id();
        int mask = member.scene.entities.pawnCollisionMask();
        for (var e : member.scene.entities.entityValues()) {
            if (e.id == ignore
                    || e.destroyed != Integer.MAX_VALUE
                    || e.carrier != 0
                    || e.kind.equals("Door") && (e.flags & 12) == 4) continue;
            if ((e.collisionFlags & mask) == 0) continue;
            if (e.containsPawn(x, y)) {
                var flags = new ArrayList<String>();
                flags.add("id=" + e.id);
                flags.add("kind=" + e.kind);
                flags.add("col=" + e.collisionFlags);
                flags.add("x=" + e.x);
                flags.add("y=" + e.y);
                flags.add("health=" + e.health);
                return "collision at the destination with " + String.join(" ", flags);
            }
        }
        return "collision at the destination (no dynamic body)";
    }

    /** The authoritative interaction prompt the server publishes for the fixture knight. */
    private static String prompt(Map<String, Object> request) throws Exception {
        var instance = active(integer(request, "id", 1500));
        if (instance == null) return text("\"ok\":false,\"error\":\"scene is not active\"");
        org.tortodrone.core.world.InteractionState interaction;
        String sourceKey = "";
        synchronized (instance.simulation()) {
            var member = instance.simulation().members.get(integer(request, "world", 0));
            if (member == null) return text("\"ok\":false,\"error\":\"no such player\"");
            interaction = member.actor().interaction();
            // An actor prompt names the content entry that spawned it, so a test case can prove
            // the stock prompt is its own station and not a neighbour inside the same area.
            var entity =
                    interaction == null ? null : instance.simulation().entities.entity(interaction.actorId());
            if (entity != null) sourceKey = entity.binding.key();
        }
        if (interaction == null) return ok("prompt", null);
        var value = new LinkedHashMap<String, Object>();
        value.put("actor", interaction.actorId());
        value.put("key", sourceKey);
        value.put("entry", interaction.entryKey() == null ? "" : interaction.entryKey());
        value.put("action", interaction.action());
        value.put(
                "description",
                interaction.description() == null
                        ? ""
                        : interaction.description().name());
        return ok("prompt", value);
    }

    private static String heal(Map<String, Object> request) throws Exception {
        var instance = active(integer(request, "id", 1500));
        if (instance == null) return text("\"ok\":false,\"error\":\"scene is not active\"");
        // A knight already at full health is a successful reset, not a refusal. A case that let a
        // monster land its hit must never leave the disposable knight dead for the next case, so
        // the reset also revives: this is a harness reset, not a normal-server feature.
        boolean healed;
        synchronized (instance.simulation()) {
            var member = instance.simulation().members.get(integer(request, "world", 0));
            if (member == null) return text("\"ok\":false,\"error\":\"no such player\"");
            healed = member.heal(integer(request, "amount", 100000));
            // A harness reset also drops every banked condition, or a curse/burn case could
            // poison the next weapon case. This is not normal-server behavior.
            member.health.clearStatus(-1);
            if (!member.health.alive()) {
                int stamp = org.tortodrone.core.world.SceneClock.now();
                member.health.revive(stamp);
                member.movement.resurrect(stamp);
                healed = true;
            }
        }
        return text("\"ok\":true,\"healed\":" + healed);
    }

    /**
     * Apply one authored damage value to the fixture knight. The heal-pad case needs a wound
     * below its maximum before it can prove the pad's native cadence; this is a harness reset,
     * not a normal-server feature.
     */
    private static String wound(Map<String, Object> request) throws Exception {
        var instance = active(integer(request, "id", 1500));
        if (instance == null) return text("\"ok\":false,\"error\":\"scene is not active\"");
        int amount = integer(request, "amount", 40);
        boolean wounded;
        int hp;
        synchronized (instance.simulation()) {
            var member = instance.simulation().members.get(integer(request, "world", 0));
            if (member == null) return text("\"ok\":false,\"error\":\"no such player\"");
            var damage = new org.tortodrone.core.world.FireCatalog.DataValue(
                    "com.threerings.projectx.dungeon.config.DamageConfig$Normal",
                    Map.of("flags", 1, "amount", (float) amount, "shouldReact", true, "majorReact", false));
            wounded = member.health.damage(damage, org.tortodrone.core.world.SceneClock.now());
            hp = member.health.state().current();
        }
        return text("\"ok\":true,\"wounded\":" + wounded + ",\"hp\":" + hp);
    }

    /**
     * Apply one authored status condition to the fixture knight. The curse and player-status
     * cases read the client's own health response to a condition the server really applies;
     * this is a harness shortcut, not a normal-server command.
     */
    private static String status(Map<String, Object> request) throws Exception {
        var instance = active(integer(request, "id", 1500));
        if (instance == null) return text("\"ok\":false,\"error\":\"scene is not active\"");
        String name = String.valueOf(request.getOrDefault("status", ""));
        var spec = instance.map().content().statuses().get(name);
        if (spec == null || spec.model("data") == null)
            return text("\"ok\":false,\"error\":\"no such authored status\"");
        var model = new org.tortodrone.core.character.StarterCatalog.Model(
                name,
                Map.of(
                        "Chance",
                        1f,
                        "Power",
                        integer(request, "power", 100),
                        "Duration",
                        integer(request, "duration", 20000)));
        Object data = spec.model("data").arguments().get("data");
        List<String> conditions;
        List<String> cursed;
        synchronized (instance.simulation()) {
            var member = instance.simulation().members.get(integer(request, "world", 0));
            if (member == null) return text("\"ok\":false,\"error\":\"no such player\"");
            member.health.condition(model, data, SceneClock.now());
            conditions = member.health.status().conditions().stream()
                    .map(condition -> condition.name())
                    .toList();
            // The native curse marks which carried items trigger it; report them so a case can
            // prove the mark landed on the weapon it really equipped.
            cursed = member.health.status().cursedItems().stream()
                    .map(String::valueOf)
                    .toList();
        }
        return text("\"ok\":true,\"status\":" + Json.stringify(conditions) + ",\"cursed\":" + Json.stringify(cursed));
    }

    /**
     * Apply one native damage impulse to a fixture actor. The lane case needs a deterministic
     * push so it can prove the body reflects off static geometry; the region is the same
     * {@code ImpartImpulse} model the stock bombs use.
     */
    private static String impulse(Map<String, Object> request) throws Exception {
        var instance = active(integer(request, "id", 1500));
        if (instance == null) return text("\"ok\":false,\"error\":\"scene is not active\"");
        int target = integer(request, "target", 0);
        float x = number(request, "x", 0f), y = number(request, "y", 0f);
        synchronized (instance.simulation()) {
            var entity = instance.simulation().entities.entityValues().stream()
                    .filter(e -> e.id == target)
                    .findFirst()
                    .orElse(null);
            if (entity == null) return text("\"ok\":false,\"error\":\"no such actor\"");
            var region = new org.tortodrone.core.world.FireCatalog.DataValue(
                    org.tortodrone.core.WireTypes.REGION_DEFAULT,
                    Map.of(
                            "shape",
                            new org.tortodrone.core.world.FireCatalog.DataValue(
                                    org.tortodrone.core.WireTypes.SHAPE_CIRCLE, Map.of("radius", 0.5f))));
            var value = new org.tortodrone.core.world.FireCatalog.DataValue(
                    "com.threerings.projectx.dungeon.config.ImpulseConfig$DamageImpulse",
                    Map.of(
                            "level",
                            13,
                            "duration",
                            integer(request, "duration", 400),
                            "translation",
                            new org.tortodrone.core.world.FireCatalog.DataValue(
                                    org.tortodrone.core.WireTypes.VECTOR2F, Map.of("x", x, "y", y))));
            var model = new org.tortodrone.core.character.StarterCatalog.Model(
                    "ImpartImpulse", Map.of("region", region, "impulse", value, "flags", integer(request, "flags", 3)));
            instance.simulation().entities.impulse(model, entity.x, entity.y, 0, SceneClock.now(), 0);
        }
        return text("\"ok\":true");
    }

    /** The live shop's served goods, so a case can buy an offer the open dialog really shows. */
    private static String goods(Map<String, Object> request, Path data) throws Exception {
        var instance = active(integer(request, "id", 1500));
        if (instance == null) return text("\"ok\":false,\"error\":\"scene is not active\"");
        String key = String.valueOf(request.getOrDefault("key", ""));
        var entry = instance.map().content().entries().stream()
                .filter(e -> e.key().equals(key))
                .findFirst()
                .orElse(null);
        if (entry == null) return text("\"ok\":false,\"error\":\"no such station entry\"");
        var town = SceneRegistry.system().town();
        var station = town.station(entry.spec().text("town-station", ""));
        if (station == null) return text("\"ok\":false,\"error\":\"no such town station\"");
        int world = store(data).worldProfile(USER, KNIGHT).worldId();
        long cycle = town.shopCycle(station.shop());
        var items = store(data).catalog();
        var result = new ArrayList<Map<String, Object>>();
        var served = town.goods(station, cycle, world);
        for (int index = 0; index < served.size(); index++) {
            var good = served.get(index);
            var definition = items.find(good.item());
            int price = good.price() >= 0
                    ? good.price()
                    : definition == null ? 0 : town.price(good.item(), definition.rarity(), true);
            var value = new LinkedHashMap<String, Object>();
            value.put("index", index);
            value.put("item", good.item());
            value.put("count", good.count());
            value.put("price", price);
            value.put("energy", good.energy());
            value.put("token", good.token());
            value.put("tokenCount", good.tokenCount());
            result.add(value);
        }
        return ok("goods", result);
    }

    /**
     * Clear the battle-sprite recharge deadlines for the harness. A deployed sprite shares one
     * cooldown across all three skills, so a sweep that presses skills 1..3 in sequence would
     * otherwise wait the stock recharge; the pose, server validation and client prediction stay
     * real. The client's own {@code _nextSkill} is reset by the probe before it presses.
     */
    private static String pet(Map<String, Object> request) throws Exception {
        var instance = active(integer(request, "id", 1500));
        if (instance == null) return text("\"ok\":false,\"error\":\"scene is not active\"");
        synchronized (instance.simulation()) {
            var member = instance.simulation().members.get(integer(request, "world", 0));
            if (member == null) return text("\"ok\":false,\"error\":\"no such player\"");
            java.util.Arrays.fill(member.pet.nextSkill, 0);
            member.pet.skill = 0;
            member.pet.lastInput = 0;
        }
        return text("\"ok\":true");
    }

    private static String profile(Path data) throws Exception {
        var open = store(data);
        WorldProfile profile = open.worldProfile(USER, KNIGHT);
        var items = new ArrayList<Map<String, Object>>();
        for (var item : profile.items()) {
            var value = new LinkedHashMap<String, Object>();
            value.put("id", item.id());
            value.put("config", item.config());
            value.put("count", item.count());
            value.put("slot", item.equippedSlot());
            value.put("level", item.level());
            value.put("heat", item.heat());
            value.put("bound", item.bound());
            items.add(value);
        }
        var out = new LinkedHashMap<String, Object>();
        out.put("ok", true);
        out.put("world", profile.worldId());
        out.put("crowns", profile.crowns());
        out.put("energy", profile.energy());
        out.put("items", items);
        return Json.stringify(out);
    }

    private static AccountStore store;

    /**
     * The fixture's own read-only view of the same storage the server owns. Building an
     * {@link AccountStore} loads the item catalogue and opens a pool, so the probe's frequent
     * profile reads share one instance instead of paying that cost on every command.
     */
    private static synchronized AccountStore store(Path data) throws IOException {
        if (store == null) store = new AccountStore(data);
        return store;
    }

    private static List<Map<String, Object>> statuses() throws Exception {
        var result = new ArrayList<Map<String, Object>>();
        for (var status : SceneRegistry.system().statuses()) {
            var value = new LinkedHashMap<String, Object>();
            value.put("template", status.templateId());
            value.put("instance", status.instanceId());
            value.put("name", status.name());
            value.put("players", status.players());
            result.add(value);
        }
        return result;
    }

    private static SceneRegistry.Instance active(int id) throws IOException {
        return SceneRegistry.system().active(id);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value, String where) throws IOException {
        if (!(value instanceof Map<?, ?> raw)) throw new IOException(where + " must be a JSON object");
        var result = new LinkedHashMap<String, Object>();
        for (var entry : raw.entrySet()) {
            if (!(entry.getKey() instanceof String key)) throw new IOException(where + " has a non-string key");
            result.put(key, entry.getValue());
        }
        return result;
    }

    private static int integer(Map<String, Object> request, String key, int fallback) {
        Object value = request.get(key);
        return value instanceof Number number ? number.intValue() : fallback;
    }

    private static float number(Map<String, Object> request, String key, float fallback) {
        Object value = request.get(key);
        return value instanceof Number number ? number.floatValue() : fallback;
    }

    private static String ok() throws IOException {
        return text("\"ok\":true");
    }

    private static String ok(String key, Object value) throws IOException {
        return text("\"ok\":true," + Json.stringify(key) + ":" + Json.stringify(value));
    }

    private static String text(String body) {
        return "{" + body + "}";
    }

    private static String error(Throwable failure) {
        try {
            return "{\"ok\":false,\"error\":" + Json.stringify(failure.toString()) + "}";
        } catch (IOException ignored) {
            return "{\"ok\":false,\"error\":\"fixture failure\"}";
        }
    }
}
