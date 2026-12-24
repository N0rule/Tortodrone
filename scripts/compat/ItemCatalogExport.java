import com.threerings.config.*;
import com.threerings.opengl.gui.config.IconConfig;
import com.threerings.projectx.dungeon.config.DungeonItemConfig;
import com.threerings.projectx.item.config.*;
import java.io.*;
import java.lang.reflect.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import org.tortodrone.character.*;
import org.tortodrone.core.character.ItemCatalog;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.character.WorldProfile;
import org.tortodrone.core.world.FireCatalog;

/** Read-only stock oracle: references and basic facts, no assets or gameplay implementations. */
public final class ItemCatalogExport {
    public static void main(String[] args) throws Exception {
        if (args.length != 2)
            throw new IllegalArgumentException("Usage: ItemCatalogExport game-directory fresh-output-directory");
        Path game = Path.of(args[0]).toRealPath(),
                out = Path.of(args[1]).toAbsolutePath().normalize();
        Path ancestor = out;
        while (!Files.exists(ancestor)) ancestor = ancestor.getParent();
        if (ancestor.toRealPath().startsWith(game) || Files.exists(out))
            throw new IOException("Choose a fresh output directory outside the installation");
        var manager = NativeConfig.load(game);
        var entries = new ArrayList<ItemCatalog.Entry>();
        var configs = new ArrayList<String>();
        for (var group : manager.bd(ItemConfig.class)) for (var raw : group.kU()) configs.add(raw.getName());
        for (String configName : configs) {
            ItemConfig item = manager.d(ItemConfig.class, configName);
            if (item == null) continue;
            String nameKey = item instanceof ItemConfig.Original original ? original.nameKey : item.getNameKey();
            IconConfig.ColorizedImage icon = item.abE();
            int rarity = item.abH();
            boolean stackable = item.abG();
            int expireDays = item.abI();
            String expireEvent = item.abJ();
            WorldProfile.Slot slot = null;
            // A stock ID, display name/icon and a player-facing definition are required.
            boolean named = nameKey != null && !nameKey.isBlank()
                    || item instanceof ItemConfig.AccessoryTicket ticket
                            && ticket.accessory != null
                            && manager.a(AccessoryConfig.class, ticket.accessory) != null;
            boolean player =
                    item.getConfigId() != 0 && named && icon != null && (expireEvent == null || expireEvent.isBlank());
            boolean levelOther = item instanceof ItemConfig.MetaMineral || item instanceof DungeonItemConfig.Present;
            if (player && levelOther) slot = WorldProfile.Slot.OTHER;
            else if (player && item instanceof ItemConfig.Level && !stackable) {
                if (item instanceof ItemConfig.HelmCostume && item.i(3, false)) slot = WorldProfile.Slot.HELM_COSTUME;
                else if (item instanceof ItemConfig.ArmorCostume && item.i(4, false))
                    slot = WorldProfile.Slot.ARMOR_COSTUME;
                else if (item instanceof ItemConfig.ShieldCostume && item.i(15, false))
                    slot = WorldProfile.Slot.SHIELD_COSTUME;
                else if (item instanceof ItemConfig.Trinket && item.i(10, false) && item.i(11, false))
                    slot = WorldProfile.Slot.TRINKET;
                else if (item instanceof ItemConfig.Helm && item.i(0, false)) slot = WorldProfile.Slot.HELM;
                else if (item instanceof ItemConfig.Armor && item.i(1, false)) slot = WorldProfile.Slot.ARMOR;
                else if (item instanceof ItemConfig.Shield && item.i(2, false)) slot = WorldProfile.Slot.SHIELD;
                else if (item instanceof ItemConfig.Sword && item.i(6, false)) slot = WorldProfile.Slot.SWORD;
                else if (item instanceof ItemConfig.Handgun && item.i(6, false)) slot = WorldProfile.Slot.GUN;
                else if (item instanceof ItemConfig.Bomb && item.i(6, false)) slot = WorldProfile.Slot.BOMB;
            } else if (player && plainPlayerType(item.getClass().getSimpleName())) slot = WorldProfile.Slot.OTHER;
            Map<String, Object> model = Map.of();
            if (slot != null && slot != WorldProfile.Slot.OTHER) {
                var a = new ArgumentMap();
                var b = new ArgumentMap();
                item.a(256, a);
                item.a(257, b);
                try {
                    model = convert(a, b);
                    if (item instanceof ItemConfig.Weapon weapon) {
                        var values = new TreeMap<>(model);
                        values.put("Weapon Idle", weapon.abW());
                        model = Map.copyOf(values);
                    }
                } catch (IOException unsupported) {
                    slot = null;
                }
                String parameter = switch (slot == null ? WorldProfile.Slot.SWORD : slot) {
                    case HELM, HELM_COSTUME -> "Helmet";
                    case ARMOR, ARMOR_COSTUME -> "Armor";
                    case SHIELD, SHIELD_COSTUME -> "Shield";
                    case TRINKET, OTHER -> null;
                    default -> "Weapon";
                };
                if (parameter != null && !(model.get(parameter) instanceof StarterCatalog.Model)) {
                    slot = null;
                    model = Map.of();
                }
            }
            boolean permanent =
                    item instanceof ItemConfig.Level l && l.isPermanent || item instanceof ItemConfig.Artifact;
            boolean locked = permanent
                    || item instanceof ItemConfig.Token
                    || item instanceof ItemConfig.Mineral
                    || item instanceof ItemConfig.Craft craft && craft.locked;
            ItemCatalog.Variant variant = item instanceof ItemConfig.Artifact
                    ? ItemCatalog.Variant.SEED_ITEM
                    : levelOther
                            ? ItemCatalog.Variant.LEVEL_ITEM
                            : item instanceof ItemConfig.Upgrade
                                    ? ItemCatalog.Variant.UPGRADE_ITEM
                                    : Set.of("Prop", "Actor", "SpecialProp")
                                                    .contains(item.getClass().getSimpleName())
                                            ? ItemCatalog.Variant.FURNITURE_ITEM
                                            : ItemCatalog.Variant.ITEM;
            Long seed = item instanceof ItemConfig.Artifact artifact ? artifact.seed : null;
            entries.add(new ItemCatalog.Entry(
                    configName,
                    item.getConfigId(),
                    item.getClass().getSimpleName(),
                    nameKey == null ? "" : nameKey,
                    rarity,
                    stackable,
                    slot,
                    item instanceof ItemConfig.Level l && l.lockOnEquip,
                    permanent,
                    locked,
                    variant,
                    seed,
                    model,
                    expireDays,
                    item.getGroup().ordinal()));
        }
        Files.createDirectories(out);
        ItemCatalog.write(out.resolve("catalog.json"), entries);
        String facts = "# Read-only stock metadata; not game assets.\n";
        for (String file : List.of("code/projectx-pcode.jar", "rsrc/config/item.dat")) {
            var digest = MessageDigest.getInstance("SHA-256");
            try (var in = Files.newInputStream(game.resolve(file))) {
                byte[] buf = new byte[65536];
                for (int n; (n = in.read(buf)) != -1; ) digest.update(buf, 0, n);
            }
            facts += file + "\t" + HexFormat.of().formatHex(digest.digest()) + "\n";
        }
        Files.writeString(out.resolve("provenance.tsv"), facts, StandardOpenOption.CREATE_NEW);
        var loaded = ItemCatalog.load(out.resolve("catalog.json"));
        System.out.println("PASS: indexed " + loaded.entries().size() + " definitions, "
                + loaded.entries().stream().filter(ItemCatalog.Entry::grantable).count()
                + " grantable player item references");
    }

    static boolean plainPlayerType(String type) {
        return Set.of(
                        "ActionItem",
                        "Craft",
                        "Recipe",
                        "Mineral",
                        "Token",
                        "Artifact",
                        "Ticket",
                        "AccessoryTicket",
                        "VariantTicket",
                        "InstantAction",
                        "SpriteEgg",
                        "Harness",
                        "Color",
                        "Eye",
                        "Height",
                        "Lockbox",
                        "Pack",
                        "GuildBond",
                        "GuildHallGlobalTicket",
                        "RenameGuild",
                        "RenameKnight",
                        "WrappingPaper",
                        "GiftBox",
                        "AnimatedAction",
                        "Lift",
                        "SpawnActor",
                        "TokenArtifact",
                        "Capsule",
                        "Vial",
                        "Upgrade",
                        "Prop",
                        "Actor",
                        "SpecialProp")
                .contains(type);
    }

    static Map<String, Object> convert(Map<String, Object> a, Map<String, Object> b) throws IOException {
        if (!a.keySet().equals(b.keySet())) throw new IOException("Color-dependent argument keys");
        var result = new TreeMap<String, Object>();
        for (var e : a.entrySet()) result.put(e.getKey(), convert(e.getValue(), b.get(e.getKey())));
        return Map.copyOf(result);
    }

    static Object convert(Object a, Object b) throws IOException {
        if (a instanceof Integer n && n == 256 && b instanceof Integer m && m == 257)
            return ItemCatalog.PlayerColor.VALUE;
        if (a instanceof ConfigReference<?> r
                && b instanceof ConfigReference<?> s
                && r.getName().equals(s.getName()))
            return new StarterCatalog.Model(r.getName(), convert(r.lh(), s.lh()));
        if (a instanceof com.threerings.opengl.renderer.config.ColorizationConfig.Normal c
                && b instanceof com.threerings.opengl.renderer.config.ColorizationConfig.Normal d
                && c.colorization == d.colorization) return new StarterCatalog.Colorization(c.colorization);
        if (a instanceof com.threerings.opengl.renderer.config.ColorizationConfig.TransNormal c
                && b instanceof com.threerings.opengl.renderer.config.ColorizationConfig.TransNormal d
                && c.clazz == d.clazz
                && c.colorization == d.colorization)
            return new StarterCatalog.TransColorization(c.clazz, c.colorization);
        if (a instanceof com.threerings.opengl.renderer.config.ColorizationConfig.CustomOffsets c
                && b instanceof com.threerings.opengl.renderer.config.ColorizationConfig.CustomOffsets d
                && c.clazz == d.clazz
                && c.offsets.equals(d.offsets))
            return new StarterCatalog.CustomColorization(c.clazz, c.offsets.hue, c.offsets.saturation, c.offsets.value);
        if (Objects.equals(a, b)
                && (a instanceof String
                        || a instanceof Integer
                        || a instanceof Boolean
                        || a instanceof Float f && Float.isFinite(f))) return a;
        // Everything else is a stock graph (compound model components, transforms, influence
        // flags, nested config references). Convert both player-colour variants to the generic
        // streamable form and keep the pair only where the stock item depends on the colour.
        if (a == null && b == null) return FireCatalog.NullValue.INSTANCE;
        if (a == null || b == null || a.getClass() != b.getClass())
            throw new IOException("Color-dependent stock model layout");
        if (a.getClass().isArray() && a.getClass().getComponentType().isPrimitive())
            throw new IOException("Unsupported primitive array item model value");
        return substitute(graph(a), graph(b));
    }

    /** One stock value as the generic streamable form the server already writes for maps. */
    static Object graph(Object value) throws IOException {
        return graph(value, 0, new IdentityHashMap<>(), new int[] {0});
    }

    private static Map<String, Object> graphArguments(
            Map<?, ?> input, int depth, IdentityHashMap<Object, Boolean> visiting, int[] nodes) throws IOException {
        if (depth > 16 || input.size() > 4096) throw new IOException("Stock item arguments exceed bounds");
        var result = new TreeMap<String, Object>();
        for (var e : input.entrySet()) {
            if (!(e.getKey() instanceof String key)
                    || key.length() > 1024
                    || key.chars().anyMatch(c -> c < 32)) throw new IOException("Invalid stock argument key");
            result.put(key, graph(e.getValue(), depth + 1, visiting, nodes));
        }
        return result;
    }

    private static Object graph(Object value, int depth, IdentityHashMap<Object, Boolean> visiting, int[] nodes)
            throws IOException {
        if (++nodes[0] > 20_000 || depth > 20) throw new IOException("Stock item argument graph exceeds bounds");
        if (value == null) return FireCatalog.NullValue.INSTANCE;
        if (value == FireCatalog.NullValue.INSTANCE) return value;
        if (value instanceof String || value instanceof Integer || value instanceof Boolean) return value;
        if (value instanceof Character c) return (int) c.charValue();
        if (value instanceof Float f && Float.isFinite(f)) return f;
        if (value instanceof Long || value instanceof Short || value instanceof Byte)
            return ((Number) value).longValue();
        if (value instanceof Double || value instanceof java.math.BigDecimal)
            throw new IOException("Unsupported exact decimal item model value");
        if (value instanceof Enum<?> e)
            return new FireCatalog.EnumValue(e.getDeclaringClass().getName(), e.name(), e.ordinal());
        if (value instanceof ConfigReference<?> ref)
            return new StarterCatalog.Model(ref.getName(), graphArguments(ref.lh(), depth + 1, visiting, nodes));
        if (visiting.put(value, Boolean.TRUE) != null)
            throw new IOException(
                    "Cyclic stock item argument: " + value.getClass().getName());
        try {
            if (value instanceof Map<?, ?> map)
                return new FireCatalog.MapValue(graphArguments(map, depth + 1, visiting, nodes));
            // A stock List field is streamed by the client's List streamer: a count and one
            // class-tagged value per element. The server writes exactly that for ArrayList.
            if (value instanceof Iterable<?> iterable) {
                var list = new ArrayList<Object>();
                for (Object item : iterable) list.add(graph(item, depth + 1, visiting, nodes));
                if (list.size() > 4096) throw new IOException("Oversized stock argument collection");
                return list;
            }
            if (value.getClass().isArray()) {
                int length = Array.getLength(value);
                if (length > 4096) throw new IOException("Oversized stock argument array");
                var list = new ArrayList<Object>();
                for (int i = 0; i < length; i++) list.add(graph(Array.get(value, i), depth + 1, visiting, nodes));
                return new FireCatalog.ListValue(
                        value.getClass().getComponentType().getName(), list);
            }
            var fields = new ArrayList<FireCatalog.FieldValue>();
            var hierarchy = new ArrayList<Class<?>>();
            for (Class<?> c = value.getClass(); c != null && c != Object.class; c = c.getSuperclass()) hierarchy.add(c);
            Collections.reverse(hierarchy);
            // The stock streamer reflects superclass-first then declared class-file order, so
            // that is the order the argument has to be written in.
            for (Class<?> c : hierarchy) {
                var declared = new ArrayList<>(Arrays.asList(c.getDeclaredFields()));
                declared.sort(streamOrder(c));
                for (Field field : declared)
                    if (!Modifier.isStatic(field.getModifiers())
                            && !Modifier.isTransient(field.getModifiers())
                            && !field.isSynthetic()
                            && Arrays.stream(field.getAnnotations())
                                    .noneMatch(a -> a.annotationType().getName().equals("com.threerings.io.u"))) {
                        try {
                            field.setAccessible(true);
                            fields.add(new FireCatalog.FieldValue(
                                    field.getName(),
                                    field.getType().getName(),
                                    graph(field.get(value), depth + 1, visiting, nodes)));
                        } catch (IllegalAccessException | RuntimeException inaccessible) {
                            throw new IOException("Unreadable stock argument field " + field, inaccessible);
                        }
                    }
            }
            return new FireCatalog.DataValue(value.getClass().getName(), fields);
        } finally {
            visiting.remove(value);
        }
    }

    /** Identity order of the class's own declared fields, matching the stock streamer. */
    private static Comparator<Field> streamOrder(Class<?> type) {
        var declared = new ArrayList<Field>();
        for (Field field : type.getDeclaredFields())
            if (!Modifier.isStatic(field.getModifiers())
                    && !Modifier.isTransient(field.getModifiers())
                    && !field.isSynthetic()) declared.add(field);
        return Comparator.comparingInt(declared::indexOf);
    }

    /**
     * Walks two converted argument maps together. Recursion stays on already converted values, so
     * a nested model is never re-interpreted as a plain object again.
     */
    private static Map<String, Object> substitute(Map<String, Object> a, Map<String, Object> b) throws IOException {
        if (!a.keySet().equals(b.keySet())) throw new IOException("Color-dependent argument keys");
        var result = new TreeMap<String, Object>();
        for (var e : a.entrySet()) result.put(e.getKey(), substitute(e.getValue(), b.get(e.getKey())));
        return Map.copyOf(result);
    }

    /** Walks the two converted variants together; only the 256/257 colour pair may differ. */
    private static Object substitute(Object a, Object b) throws IOException {
        if (a instanceof Integer n && n == 256 && b instanceof Integer m && m == 257)
            return ItemCatalog.PlayerColor.VALUE;
        if (a instanceof StarterCatalog.Model m
                && b instanceof StarterCatalog.Model n
                && m.name().equals(n.name()))
            return new StarterCatalog.Model(m.name(), substitute(m.arguments(), n.arguments()));
        if (a instanceof FireCatalog.DataValue x
                && b instanceof FireCatalog.DataValue y
                && x.type().equals(y.type())
                && x.fields().size() == y.fields().size()) {
            var fields = new ArrayList<FireCatalog.FieldValue>();
            for (int i = 0; i < x.fields().size(); i++) {
                var left = x.fields().get(i);
                var right = y.fields().get(i);
                if (!left.name().equals(right.name()) || !left.type().equals(right.type()))
                    throw new IOException("Color-dependent stock model layout");
                fields.add(
                        new FireCatalog.FieldValue(left.name(), left.type(), substitute(left.value(), right.value())));
            }
            return new FireCatalog.DataValue(x.type(), fields);
        }
        if (a instanceof FireCatalog.ListValue x
                && b instanceof FireCatalog.ListValue y
                && x.componentType().equals(y.componentType())
                && x.values().size() == y.values().size()) {
            var values = new ArrayList<Object>();
            for (int i = 0; i < x.values().size(); i++)
                values.add(substitute(x.values().get(i), y.values().get(i)));
            return new FireCatalog.ListValue(x.componentType(), values);
        }
        if (a instanceof FireCatalog.MapValue x
                && b instanceof FireCatalog.MapValue y
                && x.values().keySet().equals(y.values().keySet())) {
            var values = new TreeMap<String, Object>();
            for (var e : x.values().entrySet())
                values.put(e.getKey(), substitute(e.getValue(), y.values().get(e.getKey())));
            return new FireCatalog.MapValue(values);
        }
        if (a instanceof java.util.List<?> x && b instanceof java.util.List<?> y && x.size() == y.size()) {
            var values = new ArrayList<Object>();
            for (int i = 0; i < x.size(); i++) values.add(substitute(x.get(i), y.get(i)));
            return values;
        }
        if (a instanceof java.math.BigDecimal || b instanceof java.math.BigDecimal)
            throw new IOException("Unsupported exact decimal item model value");
        if (Objects.equals(a, b)) return a;
        throw new IOException("Color-dependent stock model value");
    }
}
