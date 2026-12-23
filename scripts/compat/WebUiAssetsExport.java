import com.threerings.config.ConfigGroup;
import com.threerings.config.ConfigManager;
import com.threerings.config.ManagedConfig;
import com.threerings.opengl.gui.config.IconConfig;
import com.threerings.opengl.renderer.config.ColorizationConfig;
import com.threerings.projectx.item.config.ItemConfig;
import com.threerings.projectx.sprites.config.BattleSpriteConfig;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.lang.reflect.Proxy;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import javax.imageio.ImageIO;
import org.tortodrone.core.Json;
import org.tortodrone.server.ClientArtworkApi;

/** Optional offline preparation using the installed client's own resolver and colorizer.
 * Output is proprietary local material: never add it to Git or redistribute without rights. */
public final class WebUiAssetsExport {
    private static Path out;
    private static Path progressFile;
    private static int completed, total, reported = -1;
    private static com.threerings.opengl.util.h images;
    private static com.threerings.media.image.ColorPository colors;
    private static final Map<String, String> items = new TreeMap<>(),
            ui = new TreeMap<>(),
            sprites = new TreeMap<>(),
            symbols = new TreeMap<>();

    public static void main(String[] args) throws Exception {
        Path game = Path.of(args[0]).toRealPath();
        out = Path.of(args[1]).toAbsolutePath().normalize();
        if (args.length > 2) progressFile = Path.of(args[2]);
        Path ancestor = out;
        while (!Files.exists(ancestor)) ancestor = ancestor.getParent();
        if (Files.exists(out) || ancestor.toRealPath().startsWith(game))
            throw new IOException("Use a fresh output outside the client installation");
        // Reflection avoids the stock JAR's com.threerings.b class/package name collision.
        Class<?> resourceType = Class.forName("com.threerings.b.f");
        var resource = resourceType.getConstructor(String.class).newInstance("rsrc/");
        ClientArtworkApi.invoke(
                ClientArtworkApi.method(resourceType, "resource directory", false, void.class, String.class),
                resource,
                game.resolve("rsrc").toString());
        var manager = (ConfigManager) ConfigManager.class
                .getConstructor(resourceType, com.threerings.util.R.class, String.class)
                .newInstance(resource, null, "config/");
        manager.init();
        colors = (com.threerings.media.image.ColorPository) ClientArtworkApi.invoke(
                ClientArtworkApi.method(
                        com.threerings.media.image.ColorPository.class,
                        "color repository factory",
                        true,
                        com.threerings.media.image.ColorPository.class,
                        resourceType),
                null,
                resource);
        var ctx = (com.threerings.opengl.util.d) Proxy.newProxyInstance(
                WebUiAssetsExport.class.getClassLoader(),
                new Class<?>[] {com.threerings.opengl.util.d.class},
                (proxy, method, values) -> switch (method.getName()) {
                    case "getResourceManager" -> resource;
                    case "getConfigManager" -> manager;
                    case "getColorPository" -> colors;
                    case "getImageCache" -> images;
                    case "getPixelScaleFactor", "getWindowScaleFactor" -> 1f;
                    default ->
                        throw new UnsupportedOperationException("Offline icon export cannot call " + method.getName());
                });
        images = new com.threerings.opengl.util.h(ctx, false);
        // ItemConfig.Level.d uses this stock style to color category masks for empty sockets.
        var style = (com.threerings.opengl.gui.config.StyleConfig) ClientArtworkApi.invoke(
                ClientArtworkApi.namedConfig(ConfigManager.class, ManagedConfig.class),
                manager,
                com.threerings.opengl.gui.config.StyleConfig.class,
                "Status/Equip Socket/Backing, Icon");
        if (style == null) throw new IOException("Client artwork socket style is missing");
        var socketStyle = (com.threerings.opengl.gui.config.StyleConfig.Original) ClientArtworkApi.invoke(
                ClientArtworkApi.method(
                        com.threerings.opengl.gui.config.StyleConfig.class,
                        "original style",
                        false,
                        com.threerings.opengl.gui.config.StyleConfig.Original.class,
                        com.threerings.opengl.util.d.class),
                style,
                ctx);
        var socketColors = ((com.threerings.opengl.gui.config.BackgroundConfig.ColorizedImage) socketStyle.background)
                .colorizations;
        Files.createDirectories(out.resolve("icons"));
        int missing = 0;
        var itemConfigs = configurations(manager, ItemConfig.class);
        var spriteConfigs = configurations(manager, BattleSpriteConfig.class);
        var harnessConfigs = configurations(manager, com.threerings.projectx.sprites.config.HarnessConfig.class);
        // Perk art is one file per perk family, shared by its three tiers: the client's own
        // SpritePerk.iconPath() strips the trailing tier suffix. Export each file once.
        var perkIcons = new TreeMap<String, String>();
        for (var perk : com.threerings.projectx.sprites.data.SpritePerk.values())
            if (perk.icon != null && !perk.icon.isBlank())
                perkIcons.putIfAbsent(
                        perk.icon, perk.icon.substring(perk.icon.lastIndexOf('/') + 1, perk.icon.length() - 4));
        var navigation = new TreeMap<String, String>();
        for (var entry : Map.ofEntries(
                        Map.entry("overview", "readyroom"),
                        Map.entry("players", "social"),
                        Map.entry("accounts", "guildhall"),
                        Map.entry("knights", "equipment"),
                        Map.entry("equipment", "loadout"),
                        Map.entry("inventory", "arsenal"),
                        Map.entry("progression", "missions"),
                        Map.entry("depot", "supplydepot"),
                        Map.entry("news", "feed"),
                        Map.entry("mailing", "mail"),
                        Map.entry("content", "arsenal"),
                        Map.entry("settings", "settings"),
                        Map.entry("logs", "notice"),
                        Map.entry("details", "help"),
                        Map.entry("edit", "forge"))
                .entrySet())
            navigation.put(entry.getKey(), "ui/hud_v2/images/icons/system/" + entry.getValue() + ".png");
        // Destinations with no system glyph borrow a client icon that already means
        // the job: the guild crest, the speech bubble for the console, and the key for
        // WebUI access. Preferences keeps the gear, so the three no longer share it.
        // Accounts uses the client's ledger folder instead of the guildhall shield,
        // and Content Catalogue uses the recipe scroll, so no two sidebar glyphs are
        // the same silhouette.
        navigation.put("accounts", "ui/hud_v2/images/icons/system/arsenal.png");
        navigation.put("content", "ui/icon/inventory/categories/icon_recipe.png");
        navigation.put("guilds", "ui/icon/social/guild.png");
        navigation.put("console", "ui/icon/context/talk.png");
        navigation.put("webui-users", "ui/icon/inventory/categories/icon_key.png");
        navigation.put("auctions", "ui/icon/market_32.png");
        navigation.put("sprites", "ui/icon/inventory/categories/icon_battlesprite.png");
        navigation.put("audit", "ui/icon/check.png");
        navigation.put("save", "ui/icon/check.png");
        navigation.put("add", "ui/icon/icon_plus.png");
        navigation.put("remove", "ui/button/dismiss-sml.png");
        var slots = Map.ofEntries(
                Map.entry("helmet", "helmet"),
                Map.entry("armor", "armor"),
                Map.entry("shield", "shield"),
                Map.entry("weapon", "sword"),
                Map.entry("trinket", "amulet"),
                Map.entry("costume", "costume"));
        // The gear tooltip's own marks: the gold swirl for a Unique Variant and the
        // cyan/magenta arrows for a bonus and a penalty. A base gear bonus has no
        // leading element icon; only a weapon's status proc does, and this page does
        // not render those.
        var resources = Map.ofEntries(
                Map.entry("crowns", "ui/icon/crown_32.png"),
                Map.entry("energy", "ui/icon/energy_32.png"),
                Map.entry("prestige", "ui/icon/prestige_16.png"),
                Map.entry("heat", "ui/window/geartip_levelbar.png"),
                Map.entry("appetite", "ui/icon/stats/appetite.png"),
                Map.entry("variants", "ui/window/tooltip_parts/icon_variant.png"),
                Map.entry("bonus", "ui/window/tooltip_parts/icon_bonus.png"),
                Map.entry("penalty", "ui/window/tooltip_parts/icon_penalty.png"),
                Map.entry("equipment", "ui/status/images/backing_slots.png"),
                Map.entry("button", "ui/button/up.png"),
                Map.entry("button-active", "ui/button/up_yellow.png"));
        // Work units: one item, one harness icon per harness config, one file per perk
        // family, three icons plus every ability, upgrade and ultimate per Sprite, and
        // one job per UI asset.
        total = itemConfigs.size()
                + harnessConfigs.size()
                + perkIcons.size()
                + spriteConfigs.stream()
                        .mapToInt(c -> 3
                                + java.util.Arrays.stream(c.skills)
                                        .mapToInt(s -> 1 + s.powerNames.length + 2)
                                        .sum())
                        .sum()
                + navigation.size()
                + slots.size()
                + resources.size()
                + 1;
        progress();
        for (var config : itemConfigs) {
            try {
                IconConfig.ColorizedImage icon = config.abE();
                if (icon != null && !icon.file.isBlank()) items.put(config.getName(), write(icon));
                else missing++;
            } catch (RuntimeException | IOException unavailable) {
                missing++;
            }
            completed++;
            progress();
        }
        for (var config : spriteConfigs) {
            for (var entry : Map.of("1", config.icon1, "2", config.icon2, "3", config.icon3)
                    .entrySet()) {
                if (entry.getValue() != null && !entry.getValue().file.isBlank())
                    try {
                        sprites.put(config.getName() + ":" + entry.getKey(), write(entry.getValue()));
                    } catch (RuntimeException | IOException unavailable) {
                        missing++;
                    }
                completed++;
                progress();
            }
        }
        for (var config : spriteConfigs)
            for (int i = 0; i < config.skills.length; i++) {
                var skill = config.skills[i];
                // The client shows one icon per ability, one per upgrade rank and one per
                // ultimate. They are small UI art, so a missing file is counted, not fatal.
                // SimpleEntry, not Map.entry: the client leaves some slots empty and a null
                // label is a missing icon, not an exporter crash.
                var units = new ArrayList<Map.Entry<String, BattleSpriteConfig.NamedIcon>>();
                units.add(new java.util.AbstractMap.SimpleEntry<>(config.getName() + ":skill:" + i, skill.name));
                for (int p = 0; p < skill.powerNames.length; p++)
                    units.add(new java.util.AbstractMap.SimpleEntry<>(
                            config.getName() + ":skill:" + i + ":power:" + p, skill.powerNames[p]));
                units.add(new java.util.AbstractMap.SimpleEntry<>(
                        config.getName() + ":skill:" + i + ":ultimate:0", skill.ultimateNameA));
                units.add(new java.util.AbstractMap.SimpleEntry<>(
                        config.getName() + ":skill:" + i + ":ultimate:1", skill.ultimateNameB));
                for (var unit : units) {
                    var icon = unit.getValue() == null ? null : unit.getValue().icon;
                    if (icon != null && !icon.file.isBlank())
                        try {
                            sprites.put(unit.getKey(), write(icon));
                        } catch (RuntimeException | IOException unavailable) {
                            missing++;
                        }
                    completed++;
                    progress();
                }
            }
        // A harness is pet gear: the gear card shows the same icon the client's harness
        // vendor and Battle Sprite tab draw. Keyed "<config>:harness", like the Sprite
        // icon tiers, so the WebUI's one spriteIcon lookup serves both.
        for (var config : harnessConfigs) {
            try {
                var icon = config.icon;
                if (icon != null && !icon.file.isBlank()) sprites.put(config.getName() + ":harness", write(icon));
                else missing++;
            } catch (RuntimeException | IOException unavailable) {
                missing++;
            }
            completed++;
            progress();
        }
        for (var entry : perkIcons.entrySet()) {
            try {
                var icon = new IconConfig.ColorizedImage();
                icon.file = entry.getKey();
                sprites.put("perk:" + entry.getValue(), write(icon));
            } catch (RuntimeException | IOException unavailable) {
                missing++;
            }
            completed++;
            progress();
        }
        for (var entry : navigation.entrySet()) {
            var icon = new IconConfig.ColorizedImage();
            icon.file = entry.getValue();
            var colorized = icon.file.contains("/categories/") || icon.file.contains("/social/");
            if (colorized) icon.colorizations = socketColors;
            ui.put("nav-" + entry.getKey(), write(icon));
            symbols.put("nav-" + entry.getKey(), writeSymbol(icon.file, colorized));
            completed++;
            progress();
        }
        for (var entry : slots.entrySet()) {
            var icon = new IconConfig.ColorizedImage();
            icon.file = "ui/icon/inventory/categories/icon_" + entry.getValue() + ".png";
            icon.colorizations = socketColors;
            ui.put("slot-" + entry.getKey(), write(icon));
            symbols.put("slot-" + entry.getKey(), writeSymbol(icon.file, true));
            completed++;
            progress();
        }
        for (var entry : resources.entrySet()) {
            var icon = new IconConfig.ColorizedImage();
            icon.file = entry.getValue();
            ui.put(entry.getKey(), write(icon));
            completed++;
            progress();
        }
        symbols.put("brand", writeSymbol("ui/icon/spiralseal.png", false));
        completed++;
        progress();
        long bytes;
        try (var walk = Files.walk(out)) {
            bytes = walk.filter(Files::isRegularFile)
                    .mapToLong(p -> {
                        try {
                            return Files.size(p);
                        } catch (IOException e) {
                            throw new UncheckedIOException(e);
                        }
                    })
                    .sum();
        }
        var manifest = new TreeMap<String, Object>();
        manifest.put("version", org.tortodrone.server.ClientArtworkSetup.MANIFEST_VERSION);
        manifest.put("items", items);
        manifest.put("ui", ui);
        manifest.put("sprites", sprites);
        manifest.put("symbols", symbols);
        manifest.put("bytes", bytes);
        manifest.put("source", "Resolved installed client icons; PNG, maximum 96 pixels; content hash deduplicated");
        manifest.put("unavailable", missing);
        Files.writeString(out.resolve("manifest.json"), Json.stringify(manifest), StandardOpenOption.CREATE_NEW);
        if (completed != total) throw new IOException("Artwork work count mismatch");
        reported = 100;
        publishProgress(100);
        System.out.println("Prepared " + items.size() + " exact item mappings, " + sprites.size()
                + " Sprite mappings and " + ui.size() + " UI assets; " + bytes + " image bytes; " + missing
                + " unavailable icons use fallback");
    }

    private static void progress() throws IOException {
        int percent = Math.min(99, (int) (100L * completed / total));
        if (percent > reported) {
            reported = percent;
            publishProgress(percent);
        }
    }

    private static void publishProgress(int percent) throws IOException {
        if (progressFile == null) return;
        Path temporary = progressFile.resolveSibling(progressFile.getFileName() + ".tmp");
        Files.writeString(temporary, Integer.toString(percent));
        Files.move(temporary, progressFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    static <T extends ManagedConfig> java.util.List<T> configurations(ConfigManager manager, Class<T> type)
            throws IOException {
        var group = ClientArtworkApi.invoke(
                ClientArtworkApi.groupAccessor(ConfigManager.class, ConfigGroup.class, ManagedConfig.class),
                manager,
                type);
        if (group == null) throw new IOException("Client artwork configuration group is missing: " + type.getName());
        var values =
                ClientArtworkApi.invoke(ClientArtworkApi.typedValues(ConfigGroup.class, ManagedConfig.class), group);
        if (!(values instanceof Iterable<?> iterable))
            throw new IOException("Client artwork configuration iteration is missing: " + type.getName());
        // Check every value before using it, including an empty group's valid iterable.
        var checked = new ArrayList<T>();
        for (var value : iterable) {
            if (!type.isInstance(value))
                throw new IOException("Wrong client artwork configuration type: " + type.getName());
            checked.add(type.cast(value));
        }
        return checked;
    }

    private static String write(IconConfig.ColorizedImage icon) throws IOException {
        if (icon.file == null || icon.file.isBlank()) throw new IOException("Missing image path");
        var zations = new ArrayList<com.threerings.media.image.b>();
        if (icon.colorizations != null)
            for (ColorizationConfig c : icon.colorizations) if (c != null) zations.add(c.getColorization(colors));
        BufferedImage original =
                images.getBufferedImage(icon.file, zations.toArray(com.threerings.media.image.b[]::new));
        if (original == null) throw new IOException("Missing image");
        return writeImage(original);
    }
    /** Inventory category art is an RGB material mask: blue is the main glyph, red its secondary ink,
     * magenta the socket backing. Remove the backing before applying the WebUI theme. */
    private static String writeSymbol(String file, boolean category) throws IOException {
        BufferedImage original = images.getBufferedImage(file, new com.threerings.media.image.b[0]);
        if (original == null) throw new IOException("Missing symbol: " + file);
        var mask = new BufferedImage(original.getWidth(), original.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < original.getHeight(); y++)
            for (int x = 0; x < original.getWidth(); x++) {
                int pixel = original.getRGB(x, y),
                        alpha = pixel >>> 24,
                        r = (pixel >>> 16) & 255,
                        g = (pixel >>> 8) & 255,
                        b = pixel & 255;
                int strength = category
                        ? (int) (Math.max(0, b - r) + Math.max(0, r - b) * 0.55)
                        : file.equals("ui/button/dismiss-sml.png")
                                ? Math.clamp((r - Math.max(g, b) - 20) * 255 / 110, 0, 255)
                                : Math.clamp(
                                        (int) Math.round((0.2126 * r + 0.7152 * g + 0.0722 * b - 64) * 255 / 160),
                                        0,
                                        255);
                mask.setRGB(x, y, ((alpha * strength / 255) << 24) | 0xffffff);
            }
        return writeImage(mask);
    }

    private static String writeImage(BufferedImage original) throws IOException {
        int width = original.getWidth(), height = original.getHeight();
        double scale = Math.min(1, 96d / Math.max(width, height));
        var image = new BufferedImage(
                Math.max(1, (int) Math.round(width * scale)),
                Math.max(1, (int) Math.round(height * scale)),
                BufferedImage.TYPE_INT_ARGB);
        var graphics = image.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            graphics.drawImage(original, 0, 0, image.getWidth(), image.getHeight(), null);
        } finally {
            graphics.dispose();
        }
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(image, "png", bytes);
        byte[] encoded = bytes.toByteArray();
        String hash;
        try {
            hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(encoded));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
        String path = "icons/" + hash + ".png";
        if (!Files.exists(out.resolve(path))) Files.write(out.resolve(path), encoded, StandardOpenOption.CREATE_NEW);
        return path;
    }
}
