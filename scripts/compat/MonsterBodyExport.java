import com.threerings.config.ConfigManager;
import com.threerings.projectx.dungeon.config.DungeonActorConfig;
import com.threerings.tudey.config.ActorConfig;
import com.threerings.tudey.shape.config.ShapeConfig;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import org.tortodrone.core.ContentFiles;
import org.tortodrone.core.Json;

/**
 * Add the native actor body to every catalogue monster spec.
 *
 * <p>The roster export carries a monster's stat block (health, speed, attacks) but not the body a
 * placement also authors: the collision flags/mask, the damage mask a knight's attack must
 * intersect, and the shape/radius the damage region tests against. A GM or wave spawn built from
 * the catalogue alone therefore arrived inert and could not be hit. This tool reads those fields
 * from the installed client's own actor config and merges them into the existing catalogue, so a
 * catalogue spawn carries the same body as a placed one. Values are never authored here.
 */
public final class MonsterBodyExport {
    private MonsterBodyExport() {}

    public static void main(String[] args) throws Exception {
        if (args.length != 2)
            throw new IllegalArgumentException("MonsterBodyExport expects game-directory content-monsters-directory");
        Path game = Path.of(args[0]).toRealPath();
        Path folder = Path.of(args[1]).toAbsolutePath().normalize();
        var manager = NativeConfig.load(game);
        Map<String, Map<String, String>> bodies = bodies(manager);
        Path catalog = folder.resolve("catalog.json");
        var document = map(Json.parseCatalog(Files.readString(catalog)), "monster catalogue");
        var types = map(document.get("types"), "monster types");
        int patched = 0, missing = 0, covered = 0;
        for (Object raw : types.values()) {
            var type = map(raw, "monster type");
            Object spec = type.get("spec");
            if (!(spec instanceof Map<?, ?>)) continue;
            covered++;
            Map<String, String> body = bodies.get(String.valueOf(type.get("actor")));
            if (body == null && type.get("configs") instanceof java.util.List<?> configs)
                for (Object config : configs) if ((body = bodies.get(String.valueOf(config))) != null) break;
            if (body == null) {
                missing++;
                continue;
            }
            @SuppressWarnings("unchecked")
            var fields = (Map<Object, Object>) spec;
            fields.putAll(body);
            patched++;
        }
        String json = Json.stringify(document) + "\n";
        Files.writeString(catalog, json);
        Files.writeString(folder.resolve("catalog.sha256"), ContentFiles.digest(catalog) + "\n");
        for (String id : new String[] {
            "almirian_crusader", "alpha_ash_tail", "arkus", "baby_mimic", "batterbot", "battlepod", "blazing_mortafire"
        }) {
            var type = map(types.get(id), "monster type " + id);
            var spec = map(type.get("spec"), "spec " + id);
            System.out.println("GFTEST BODY " + id + " damage-mask=" + spec.get("damage-mask") + " radius="
                    + spec.get("radius") + " shape=" + spec.get("shape") + " collision-flags="
                    + spec.get("collision-flags") + " collision-mask=" + spec.get("collision-mask"));
        }
        System.out.printf(
                "PASS: added the native body to %d of %d catalogue specs (%d had no resolved actor)%n",
                patched, covered, missing);
    }

    /** Every resolved monster actor config and the body fields a placement would write. */
    private static Map<String, Map<String, String>> bodies(ConfigManager manager) {
        var bodies = new TreeMap<String, Map<String, String>>();
        for (var config : manager.be(ActorConfig.class).kT()) {
            DungeonActorConfig.Monster monster;
            try {
                monster = (DungeonActorConfig.Monster) config.ah(manager);
            } catch (RuntimeException unresolved) {
                continue;
            }
            if (monster == null) continue;
            var body = new TreeMap<String, String>();
            Object shape = field(monster, "shape");
            if (shape != null) {
                body.put("shape", shape.getClass().getSimpleName());
                number(body, "radius", shape, "radius");
                number(body, "width", shape, "width");
                number(body, "height", shape, "height");
                if (shape instanceof ShapeConfig geometry) {
                    try {
                        var bounds = geometry.getBounds();
                        body.put("bounds-min-x", Float.toString(bounds.tk().x));
                        body.put("bounds-min-y", Float.toString(bounds.tk().y));
                        body.put("bounds-max-x", Float.toString(bounds.tl().x));
                        body.put("bounds-max-y", Float.toString(bounds.tl().y));
                    } catch (RuntimeException unresolvedBounds) {
                        // A decayed shape adds nothing; the radius field already written suffices.
                    }
                }
            }
            flag(body, "is-static", monster, "isStatic");
            integer(body, "collision-flags", monster, "collisionFlags");
            integer(body, "collision-mask", monster, "collisionMask");
            integer(body, "damage-mask", monster, "damageMask");
            integer(body, "impulse-level", monster, "impulseLevel");
            flag(body, "block-damage", monster, "blockDamage");
            bodies.put(config.getName(), body);
        }
        return bodies;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value, String what) {
        if (!(value instanceof Map<?, ?>)) throw new IllegalArgumentException(what + " is not an object");
        return (Map<String, Object>) value;
    }

    private static void number(Map<String, String> out, String name, Object target, String field) {
        Object value = field(target, field);
        if (value instanceof Number number) out.put(name, Float.toString(number.floatValue()));
    }

    private static void integer(Map<String, String> out, String name, Object target, String field) {
        Object value = field(target, field);
        if (value instanceof Number number) out.put(name, Integer.toString(number.intValue()));
    }

    private static void flag(Map<String, String> out, String name, Object target, String field) {
        Object value = field(target, field);
        if (value instanceof Boolean flag) out.put(name, Boolean.toString(flag));
    }

    private static Object field(Object target, String name) {
        if (target == null) return null;
        for (Class<?> type = target.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(target);
            } catch (NoSuchFieldException absent) {
                // The field belongs to a superclass; keep walking.
            } catch (ReflectiveOperationException | RuntimeException unavailable) {
                return null;
            }
        }
        return null;
    }
}
