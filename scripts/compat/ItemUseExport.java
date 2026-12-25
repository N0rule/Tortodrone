import com.threerings.config.ConfigGroup;
import com.threerings.config.ConfigManager;
import com.threerings.projectx.dungeon.config.DungeonActionConfig;
import com.threerings.projectx.dungeon.config.DungeonItemConfig;
import com.threerings.projectx.item.config.ItemConfig;
import com.threerings.tudey.config.ActionConfig;
import com.threerings.tudey.config.TargetConfig;
import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.tortodrone.core.Json;

/** Exports instant heals, self-damage, spawn-actor props and carryable lifts for owned bag items. */
public final class ItemUseExport {
    private ItemUseExport() {}

    /** Writes the global item-use catalogue consumed by {@code MapYaml.prepare}. */
    public static void main(String[] args) throws Exception {
        Path game = Path.of(args[0]).toRealPath(), out = Path.of(args[1]).toAbsolutePath();
        if (out.startsWith(game) || Files.exists(out))
            throw new IOException("Choose a fresh output outside the client");
        var manager = NativeConfig.load(game);
        var uses = new TreeMap<String, Map<String, Object>>();
        for (var config : itemGroup(manager).kT()) {
            // ConfigGroup.kT is the original definition order; every stock item-use entry is
            // its own native config, so no derived instance has to be resolved here.
            ItemConfig original = config;
            if (original instanceof DungeonItemConfig.InstantAction instant) {
                var use = instant(manager, instant);
                if (use != null) uses.put(config.getName(), use);
            } else if (original instanceof ItemConfig.SpawnActor spawn) {
                if (spawn.actor == null) continue;
                var values = new TreeMap<String, String>();
                values.put("actor.config", spawn.actor.getName());
                SceneContentExport.writeActor(manager, values, "actor.", spawn.actor);
                uses.put(config.getName(), fields("spawn-actor", values));
            } else if (original instanceof ItemConfig.Lift lift) {
                if (lift.lift == null) continue;
                var actor = manager.a(com.threerings.tudey.config.ActorConfig.class, lift.lift);
                if (actor == null
                        || !(actor.ah(manager)
                                instanceof com.threerings.projectx.config.ProjectXActorConfig.Lift nativeLift))
                    throw new IOException("Unresolved lift actor " + lift.lift.getName());
                var values = new TreeMap<String, String>();
                SceneContentExport.writeLift(manager, values, "lift.", lift.lift, nativeLift, true);
                uses.put(config.getName(), fields("lift", values));
            }
        }
        Files.writeString(out, Json.stringify(Map.of("format", 1, "items", uses)), StandardOpenOption.CREATE_NEW);
        System.out.println("Exported " + uses.size() + " item-use definitions to " + out);
    }

    private static Map<String, Object> itemUse(String kind) {
        var use = new TreeMap<String, Object>();
        use.put("kind", kind);
        return use;
    }

    private static Map<String, Object> fields(String kind, Map<String, String> values) {
        var use = itemUse(kind);
        use.putAll(values);
        return use;
    }

    /** Native InstantAction is usable only when its action targets the activator itself. */
    private static Map<String, Object> instant(ConfigManager manager, DungeonItemConfig.InstantAction instant)
            throws Exception {
        var action = instant.action;
        if (action instanceof DungeonActionConfig.Heal heal
                && action.getClass() == DungeonActionConfig.Heal.class
                && heal.maximum == 0
                && heal.current > 0
                && heal.target instanceof TargetConfig.Activator) {
            var use = itemUse("heal");
            use.put("heal", heal.current);
            return use;
        }
        var damage = damageTarget(action);
        if (damage == null) return null;
        var use = itemUse("lethal");
        use.put("damage", org.tortodrone.core.world.FireCatalog.valueJson(FireCatalogExport.argumentValue(damage)));
        var achievement = achievementTarget(action);
        if (achievement != null) use.put("achievement", achievement);
        return use;
    }

    /** The stock {@code Instant/Lethal Damage} compound is a self-damage step followed by
     *  {@code ProjectXActionConfig.UnlockAchievement}; the hidden {@code CASINO_WHAMMIE}
     *  type has no predicate of its own, so this action is its only grant evidence. */
    private static String achievementTarget(ActionConfig action) throws IOException {
        if (action instanceof com.threerings.projectx.config.ProjectXActionConfig.UnlockAchievement unlock
                && unlock.target instanceof TargetConfig.Activator) {
            if (unlock.type == null || unlock.type == com.threerings.projectx.data.Achievement.Type.UNUSED)
                throw new IOException("UnlockAchievement without a native achievement type");
            return unlock.type.name();
        }
        if (action instanceof ActionConfig.Compound compound) {
            String found = null;
            for (var child : compound.actions) {
                var achievement = achievementTarget(child);
                if (achievement == null) continue;
                if (found != null) throw new IOException("Multiple achievement steps in one instant action");
                found = achievement;
            }
            return found;
        }
        return null;
    }

    private static Object damageTarget(ActionConfig action) throws Exception {
        if (action instanceof DungeonActionConfig.DamageTarget hit && hit.target instanceof TargetConfig.Activator)
            return hit.damage;
        if (action instanceof ActionConfig.Compound compound) {
            Object found = null;
            for (var child : compound.actions) {
                var damage = damageTarget(child);
                if (damage == null) continue;
                if (found != null) throw new IOException("Multiple self-damage steps in one instant action");
                found = damage;
            }
            return found;
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static ConfigGroup<ItemConfig> itemGroup(ConfigManager cm) throws Exception {
        List<Method> methods = new ArrayList<>(Arrays.stream(cm.getClass().getMethods())
                .filter(m -> m.getParameterCount() == 1 && m.getParameterTypes()[0] == Class.class)
                .filter(m -> ConfigGroup.class.isAssignableFrom(m.getReturnType()))
                .filter(m -> !Modifier.isStatic(m.getModifiers()))
                .toList());
        if (methods.size() != 1) throw new IOException("Cannot identify native ItemConfig group accessor");
        Object result = methods.getFirst().invoke(cm, ItemConfig.class);
        if (!(result instanceof ConfigGroup<?> group)) throw new IOException("Native item group unavailable");
        return (ConfigGroup<ItemConfig>) group;
    }
}
