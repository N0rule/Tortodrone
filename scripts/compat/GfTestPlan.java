import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import org.tortodrone.core.Json;
import org.tortodrone.core.Yaml;
import org.tortodrone.core.world.FireCatalog;
import org.tortodrone.core.world.KnightCombat;

/**
 * Case expansion for the {@code gftest} graphical scenario.
 *
 * <p>The plan is derived from committed content, never from a hand-maintained list: one
 * representative per weapon combat graph, one monster per catalogue family (all catalogue types
 * with {@code --full}), the deployed battle sprites, the live town stations and the harness
 * system cases. Every case carries enough data for {@link GfTestProbe} to drive it and for
 * {@code report.json} to explain a skip without guessing.
 */
public final class GfTestPlan {
    private GfTestPlan() {}

    /** One matchable case. {@code data} is a JSON-friendly snapshot of what to drive. */
    public record Case(String id, String group, String kind, String target, Map<String, Object> data, String skip) {
        public boolean skipped() {
            return skip != null && !skip.isEmpty();
        }

        public Map<String, Object> toJson(String status, String detail) {
            var value = new LinkedHashMap<String, Object>();
            value.put("id", id);
            value.put("group", group);
            value.put("kind", kind);
            value.put("target", target);
            value.put("status", status);
            value.put("detail", detail == null ? "" : detail);
            if (skipped()) value.put("skip", skip);
            value.put("data", data);
            return value;
        }
    }

    /** Every case in execution order. */
    public static List<Case> all(Path content, List<Map<String, Object>> liveStations, boolean full) {
        return all(content, liveStations, full, false);
    }

    /**
     * Every case in execution order. {@code authoredCharge} runs without the disposable sandbox's
     * compressed charge times, so the value comparison and the stock-timing hold are meaningful.
     */
    public static List<Case> all(
            Path content, List<Map<String, Object>> liveStations, boolean full, boolean authoredCharge) {
        var cases = new ArrayList<Case>();
        // Everything runs in the authored test scene: the weapons, monster and sprite cases use
        // its open floor, and the station layout on the same map supplies the live service checks.
        var weapons = weapons(content, full);
        // One sword owns the mask probe: its exported graph supplies the authored damage flags,
        // so the case proves the matching mask takes damage while a different mask does not.
        var maskSource = weapons.stream()
                .filter(c -> "weapon".equals(c.kind())
                        && "Sword".equalsIgnoreCase(String.valueOf(c.data().get("category"))))
                .findFirst()
                .orElse(null);
        cases.addAll(weapons);
        cases.addAll(monsters(content, full));
        cases.addAll(sprites(content, full));
        cases.addAll(systems(content, full, authoredCharge, maskSource == null ? null : maskSource.data()));
        cases.addAll(stations(liveStations, full));
        return cases;
    }

    /** Keep only cases whose id, group, kind or target contains {@code only}. */
    public static List<Case> only(List<Case> cases, String only) {
        if (only == null || only.isBlank()) return cases;
        String needle = only.toLowerCase(Locale.ROOT);
        return cases.stream()
                .filter(c -> c.id().toLowerCase(Locale.ROOT).contains(needle)
                        || c.group().toLowerCase(Locale.ROOT).contains(needle)
                        || c.kind().toLowerCase(Locale.ROOT).contains(needle)
                        || c.target().toLowerCase(Locale.ROOT).contains(needle))
                .toList();
    }

    /** Movement and native item-service systems that are not tied to a town station. */
    public static List<Case> systems(
            Path content, boolean full, boolean authoredCharge, Map<String, Object> maskSource) {
        var cases = new ArrayList<Case>();
        cases.add(new Case(
                "system-movement",
                "system",
                "movement",
                "movement",
                new LinkedHashMap<>(Map.of("seconds", full ? 2.0 : 1.0)),
                null));
        cases.add(new Case(
                "system-heating",
                "system",
                "heating",
                "Weapon/Sword/Proto Sword",
                new LinkedHashMap<>(Map.of("item", "Weapon/Sword/Proto Sword", "crystals", 1, "level", 0)),
                null));
        cases.add(new Case(
                "system-knight-damage",
                "system",
                "damage",
                "Monster/Undead/Soldier of Almire",
                new LinkedHashMap<>(Map.of("config", "Monster/Undead/Soldier of Almire")),
                null));
        // The Rocket Puppy's stock rocket is a straight projectile with typed damage. Its own
        // blast must not hurt it, so the case uses the stock placement defaults.
        cases.add(new Case(
                "system-knight-death",
                "system",
                "death",
                "Monster/Construct/Gun Puppy/Rocket Puppy",
                new LinkedHashMap<>(Map.of("config", "Monster/Construct/Gun Puppy/Rocket Puppy")),
                null));
        var healPad = healPad(content);
        cases.add(new Case(
                "system-heal-pad",
                "system",
                "heal-pad",
                "test/combat_lab heal pad",
                healPad == null ? new LinkedHashMap<>() : healPad,
                healPad == null ? "The test map authors no heal pad" : null));
        // Only the uncompressed run can compare the client's weapon timings with the shipped
        // content: the disposable sandbox deliberately shortens both sides.
        if (authoredCharge)
            cases.add(new Case(
                    "system-charge-config",
                    "system",
                    "charge-config",
                    "authored weapon charge times",
                    new LinkedHashMap<>(),
                    null));
        var masks = masks(maskSource);
        cases.add(new Case(
                "system-damage-masks",
                "system",
                "masks",
                "exported damage masks",
                masks == null ? new LinkedHashMap<>() : masks,
                masks == null ? "No exported sword damage flags to probe the masks with" : null));
        var curseItem = maskSource == null ? "Weapon/Sword/Proto Sword" : String.valueOf(maskSource.get("item"));
        cases.add(new Case(
                "system-curse-use",
                "system",
                "curse",
                curseItem,
                new LinkedHashMap<>(Map.of("item", curseItem, "status", "Curse", "power", 100, "duration", 20000)),
                null));
        cases.add(new Case(
                "system-player-status",
                "system",
                "player-status",
                "Fire",
                new LinkedHashMap<>(Map.of("status", "Fire", "power", 100, "duration", 5000)),
                null));
        var lane = lane(content);
        cases.add(new Case(
                "system-impulse",
                "system",
                "impulse",
                "test/combat_lab impulse lane",
                lane == null ? new LinkedHashMap<>() : lane,
                lane == null ? "The test map authors no impulse lane" : null));
        return cases;
    }

    /**
     * The mask probe's weapon and two masks: one bit the exported damage flags carry and one bit
     * they do not. A hit must reach only the matching dummy.
     */
    private static Map<String, Object> masks(Map<String, Object> source) {
        if (source == null) return null;
        int flags = integer(source.get("flags"), 0);
        if (flags == 0) return null;
        int matching = flags & -flags;
        int other = 1;
        while ((other & flags) != 0) other <<= 1;
        var data = new LinkedHashMap<String, Object>();
        data.put("item", source.get("item"));
        data.put("category", source.get("category"));
        data.put("flags", flags);
        data.put("matching", matching);
        data.put("other", other);
        return data;
    }

    /**
     * The impulse lane: the closed iron gate in the mechanics corner is the retaining wall. The
     * probe starts a body 4.2 units west of its face and pushes it east with one native impulse;
     * a static wall must stop it, because impulses only reflect off terrain and static geometry.
     */
    private static Map<String, Object> lane(Path content) {
        try {
            var actors = map(
                    Yaml.read(content.resolve("maps/test/combat_lab/actors.yml"))
                            .get("actors"),
                    "actors");
            for (var entry : actors.entrySet()) {
                var actor = map(entry.getValue(), "actor");
                if (!Boolean.FALSE.equals(actor.get("start-open"))) continue;
                float wallX = number(actor, "x");
                float wallY = number(actor, "y");
                var data = new LinkedHashMap<String, Object>();
                data.put("wall-x", wallX);
                data.put("wall-width", number(actor, "width"));
                data.put("from-x", wallX - 4.2f);
                data.put("from-y", wallY);
                data.put("push-x", 6f);
                data.put("push-y", 0f);
                data.put("push-ms", 400);
                return data;
            }
            return null;
        } catch (IOException invalid) {
            return null;
        }
    }

    /** The authored heal pad's own placement and native heal amount. */
    private static Map<String, Object> healPad(Path content) {
        try {
            var actors = map(
                    Yaml.read(content.resolve("maps/test/combat_lab/actors.yml"))
                            .get("actors"),
                    "actors");
            for (var entry : actors.entrySet()) {
                var actor = map(entry.getValue(), "actor");
                if (Boolean.TRUE.equals(actor.get("heal-pad"))) {
                    var data = new LinkedHashMap<String, Object>();
                    data.put("x", number(actor, "x"));
                    data.put("y", number(actor, "y"));
                    data.put("heal", integer(actor, "heal"));
                    return data;
                }
            }
            return null;
        } catch (IOException invalid) {
            return null;
        }
    }

    /**
     * One live station per kind by default, every deployed station with {@code --full}. The
     * fixture reads the authored station layout in the test scene, so coordinates are real scene
     * placements and no Haven trip is needed.
     */
    public static List<Case> stations(List<Map<String, Object>> live, boolean full) {
        var cases = new ArrayList<Case>();
        var seen = new LinkedHashSet<String>();
        var sorted = new ArrayList<>(live);
        sorted.sort(
                Comparator.comparing((Map<String, Object> s) -> text(s, "kind")).thenComparing(s -> text(s, "key")));
        for (var station : sorted) {
            String kind = text(station, "kind");
            if (kind.isEmpty()) continue;
            if (!full && !seen.add(kind)) continue;
            var data = new LinkedHashMap<String, Object>(station);
            data.remove("name");
            data.remove("title");
            var trade = trade(text(station, "key"));
            if (trade != null) data.put("trade", trade);
            String id = "station-" + slug(kind) + "-" + slug(text(station, "key"));
            cases.add(new Case(
                    id,
                    "town",
                    "station",
                    kind,
                    data,
                    expectedDialog(kind) == null && !kind.equals("OpenArsenal")
                            ? "No native dialog class is mapped for " + kind
                            : null));
        }
        return cases;
    }

    /**
     * The three trade round-trips the fixture seeds: buy a served good, craft the first catalogue
     * recipe and unbind one granted bound armour piece. Every target comes from the same authored
     * combat-lab stations the probe already opens.
     */
    private static Map<String, Object> trade(String key) {
        return switch (key) {
            case "gftest_shop" -> new LinkedHashMap<>(Map.of("type", "buy"));
            case "gftest_catalog_crafter" ->
                new LinkedHashMap<>(Map.of(
                        "type",
                        "craft",
                        "index",
                        0,
                        "recipe",
                        "Sprite/Food/Divine Dust",
                        "output",
                        "Food/Divine Dust",
                        "ingredients",
                        List.of(
                                Map.of("config", "Material/Blast Powder", "count", 2),
                                Map.of("config", "Mineral/Inventory/Luminite", "count", 10)),
                        "crowns",
                        25));
            case "gftest_unbinder" ->
                new LinkedHashMap<>(Map.of("type", "unbind", "item", "Gear/Armor/Cobalt Armor", "energy", 200));
            default -> null;
        };
    }

    /** The native dialog class the stock client opens for a station kind, or null for a client window. */
    public static String expectedDialog(String kind) {
        return switch (kind) {
            case "OpenShop" -> "com.threerings.projectx.shop.data.ShopDialogInfo";
            case "OpenHarnessInstaller" -> "com.threerings.projectx.sprites.data.HarnessDialogInfo";
            case "OpenDepot" -> "com.threerings.projectx.exchange.data.DepotDialogInfo";
            case "OpenUnbinder" -> "com.threerings.projectx.craft.data.UnbindDialogInfo";
            case "OpenAccessorizer" -> "com.threerings.projectx.craft.data.AccessoryDialogInfo";
            case "OpenVariantMaker" -> "com.threerings.projectx.craft.data.VariantMakerDialogInfo";
            case "OpenCrafter", "OpenCatalogCrafter", "OpenGuildCatalogCrafter" ->
                "com.threerings.projectx.craft.data.CrafterDialogInfo";
            // The server answers this with a native controller action, not TownDialogInfo.
            case "OpenArsenal" -> null;
            // The stock client derives this dialog itself from the forced auction command.
            case "OpenAuction" -> "com.threerings.projectx.auction.data.AuctionDialogInfo";
            default -> "";
        };
    }

    /** One representative per distinct combat graph; a graph no equippable item owns is a skip. */
    public static List<Case> weapons(Path content, boolean full) throws UncheckedIOException {
        try {
            var items = map(Yaml.read(content.resolve("items/weapons.yml")).get("items"), "weapons");
            var bindings = map(
                    map(
                                    Json.parseCatalog(
                                            Files.readString(content.resolve("_internal/item-bindings.json"))),
                                    "bindings")
                            .get("items"),
                    "item bindings");
            var legacy = legacyConfigs(content);
            var fires = FireCatalog.load(content.resolve("_internal/fires.json.gz"));
            var fireActivities = new HashSet<String>();
            for (var fire : fires.entries()) fireActivities.add(fire.weaponConfig() + "/" + fire.activity());
            var groups = new LinkedHashMap<String, List<String>>();
            for (String key : items.keySet())
                groups.computeIfAbsent(
                                signature(map(items.get(key), "weapon " + key).get("combat")), k -> new ArrayList<>())
                        .add(key);
            var cases = new ArrayList<Case>();
            for (var group : groups.values()) {
                String category = String.valueOf(map(items.get(group.getFirst()), "weapon " + group.getFirst())
                        .get("category"));
                // Bombs have no quick attacks: a tap resolves to INCOMPLETE, so their only
                // stock action is a held charge. Even the default plan charges them.
                boolean mainCharged = full || "Bomb".equalsIgnoreCase(category);
                String chosen = choose(
                        group,
                        items,
                        bindings,
                        legacy,
                        fireActivities,
                        mainCharged ? KnightCombat.CHARGED : KnightCombat.NORMAL);
                String id = "weapon-" + slug(chosen == null ? group.getFirst() : chosen);
                if (chosen == null) {
                    cases.add(new Case(
                            id,
                            "weapons",
                            "weapon",
                            group.getFirst(),
                            new LinkedHashMap<>(Map.of("items", group.size())),
                            "No equippable stock item with an exported fire graph owns this combat signature"));
                    continue;
                }
                cases.add(weaponCase(id, chosen, items, bindings, group.size(), mainCharged, fires));
                // The default plan drives every weapon's unique charge graph, not only bombs.
                // A group keeps its normal case and gains a second, charged case when a
                // sibling owns an exported CHARGED graph; --full already charges the main one.
                if (!full && !mainCharged) {
                    String charged = choose(group, items, bindings, legacy, fireActivities, KnightCombat.CHARGED);
                    if (charged != null)
                        cases.add(weaponCase(
                                "weapon-" + slug(charged) + "-charge",
                                charged,
                                items,
                                bindings,
                                group.size(),
                                true,
                                fires));
                }
            }
            cases.sort(Comparator.comparing(c -> text(c.data(), "category") + "/" + c.id()));
            return cases;
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /** The lowest-rarity equippable item in one combat signature with the exported activity. */
    private static String choose(
            List<String> group,
            Map<String, Object> items,
            Map<String, Object> bindings,
            Set<String> legacy,
            Set<String> fireActivities,
            int activity)
            throws IOException {
        String chosen = null;
        int rarity = Integer.MAX_VALUE;
        for (String key : group) {
            var binding = map(bindings.get(key), "binding " + key);
            if (!Boolean.TRUE.equals(binding.get("equipment"))
                    || binding.get("config") == null
                    || legacy.contains(String.valueOf(binding.get("config")))) continue;
            var item = map(items.get(key), "weapon " + key);
            // A stock item only reaches the live server through an exported fire graph.
            // Requiring the exact activity the case drives keeps the plan content-derived
            // and turns a genuinely unexported developer variant into an explicit skip.
            if (!fireActivities.contains(binding.get("config") + "/" + activity)) continue;
            int value = integer(item.get("rarity"), 0);
            if (value < rarity || value == rarity && (chosen == null || key.compareTo(chosen) < 0)) {
                chosen = key;
                rarity = value;
            }
        }
        return chosen;
    }

    /** One probe case for a chosen weapon, including the stock charge time its animation needs. */
    private static Case weaponCase(
            String id,
            String key,
            Map<String, Object> items,
            Map<String, Object> bindings,
            int siblings,
            boolean charge,
            FireCatalog fires)
            throws IOException {
        var item = map(items.get(key), "weapon " + key);
        var binding = map(bindings.get(key), "binding " + key);
        var data = new LinkedHashMap<String, Object>();
        data.put("item", binding.get("config"));
        data.put("name", item.get("name"));
        data.put("category", item.get("category"));
        data.put("charge", charge);
        if (charge) data.put("chargeMs", chargeMilliseconds(item));
        // The exported graph supplies the hit expectations: its damage flags let the mask probe
        // exist and its largest impulse records the authored shove. A weapon-level pull is not
        // asserted here: the bomb implosions are point-blank and their own Shock spasm makes the
        // stock engine drop the impulse, so the deterministic pull proof is the impulse case.
        var scan = scanWeapon(
                fires, String.valueOf(binding.get("config")), charge ? KnightCombat.CHARGED : KnightCombat.NORMAL);
        if (scan.flags != 0) data.put("flags", scan.flags);
        if (scan.impulse > 0) data.put("impulse", scan.impulse);
        data.put("siblings", siblings);
        return new Case(id, "weapons", "weapon", String.valueOf(binding.get("config")), data, null);
    }

    /** What one exported attack graph does that the probe can check beyond the health delta. */
    private record WeaponScan(int flags, float impulse) {}

    private static WeaponScan scanWeapon(FireCatalog fires, String config, int activity) {
        var fire = fires.find(config, activity);
        if (fire == null) return new WeaponScan(0, 0);
        var scan = new WeaponScanBuilder();
        for (var ref : fire.fireRefs()) scan.walk(ref.action());
        return new WeaponScan(scan.flags, scan.impulse);
    }

    /** Walks every action, including projectiles and their detonations, for flags and impulses. */
    private static final class WeaponScanBuilder {
        int flags;
        float impulse;

        void walk(FireCatalog.Action action) {
            if (action == null) return;
            var config = action.config();
            if (config != null) {
                if (action.kind() == FireCatalog.Kind.DAMAGE_REGION || action.kind() == FireCatalog.Kind.DAMAGE_TARGET)
                    flags |= damageFlags(config.arguments().get("damage"));
                Object raw = config.arguments().get("impulse");
                if (raw instanceof FireCatalog.DataValue impulse) {
                    Object translation = org.tortodrone.core.world.SceneDamage.field(impulse, "translation");
                    float x = org.tortodrone.core.world.SceneDamage.number(translation, "x", 0);
                    float y = org.tortodrone.core.world.SceneDamage.number(translation, "y", 0);
                    float magnitude = (float) Math.hypot(x, y);
                    if (magnitude > this.impulse) this.impulse = magnitude;
                }
            }
            for (var child : action.children()) walk(child);
            var actor = action.actor();
            if (actor != null) {
                walk(actor.detonation());
                for (var timer : actor.timers()) walk(timer.action());
            }
        }
    }

    private static int damageFlags(Object damage) {
        if (!(damage instanceof FireCatalog.DataValue value)) return 0;
        if (value.type().endsWith("$Compound")) {
            Object raw = org.tortodrone.core.world.SceneDamage.field(value, "damages");
            if (raw instanceof FireCatalog.ListValue list) {
                int flags = 0;
                for (Object child : list.values()) flags |= damageFlags(child);
                return flags;
            }
            return 0;
        }
        return Math.round(org.tortodrone.core.world.SceneDamage.number(value, "flags", 0));
    }

    /** The client config name to its authored full-charge time, for the authored-timing probe. */
    public static Map<String, Integer> authoredCharges(Path content) throws IOException {
        var items = map(Yaml.read(content.resolve("items/weapons.yml")).get("items"), "weapons");
        var bindings = map(
                map(Json.parseCatalog(Files.readString(content.resolve("_internal/item-bindings.json"))), "bindings")
                        .get("items"),
                "item bindings");
        var times = new LinkedHashMap<String, Integer>();
        for (var entry : items.entrySet()) {
            var item = map(entry.getValue(), "weapon " + entry.getKey());
            Object combat = item.get("combat");
            Object charge = combat instanceof Map<?, ?> raw ? raw.get("charge") : null;
            if (charge == null) continue;
            var binding = map(bindings.get(entry.getKey()), "binding " + entry.getKey());
            if (binding.get("config") == null) continue;
            times.put(String.valueOf(binding.get("config")), chargeMilliseconds(item));
        }
        return times;
    }

    /** The item's own required hold time; the stock client weapon default is 2000 ms. */
    private static int chargeMilliseconds(Map<String, Object> item) {
        Object combat = item.get("combat");
        Object charge = combat instanceof Map<?, ?> raw ? raw.get("charge") : null;
        return charge instanceof Map<?, ?> raw ? integer(raw.get("fullChargeAfterMs"), 2000) : 2000;
    }

    /** One monster per catalogue family by default; every supported type with {@code --full}. */
    public static List<Case> monsters(Path content, boolean full) throws UncheckedIOException {
        try {
            var types = map(
                    map(Json.parseCatalog(Files.readString(content.resolve("monsters/catalog.json"))), "catalog")
                            .get("types"),
                    "monster types");
            var keys = new ArrayList<>(types.keySet());
            Collections.sort(keys);
            var cases = new ArrayList<Case>();
            var families = new LinkedHashSet<String>();
            for (String id : keys) {
                var type = map(types.get(id), "monster " + id);
                // The catalogue lists every observed stock type; the unsupported ones carry a
                // reason (an unhandled action config) and the server refuses to spawn them.
                if (!Boolean.TRUE.equals(type.get("supported"))) continue;
                String family = String.valueOf(type.getOrDefault("family", "No Family"));
                if (!full && !families.add(family)) continue;
                var data = new LinkedHashMap<String, Object>();
                data.put("id", id);
                data.put("display", type.get("display"));
                data.put("family", family);
                data.put("config", type.get("config"));
                data.put("actor", type.get("actor"));
                cases.add(new Case("monster-" + slug(id), "monsters", "monster", id, data, null));
            }
            return cases;
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /**
     * Three base battle sprites by default; every deployed sprite config with {@code --full}.
     *
     * <p>Each case carries the effect its stock fire graph actually has, because the seeded sprite
     * has no power ranks or ultimate and always fires the {@code |0|0|NORMAL} graph. The probe
     * then requires the matching authoritative result instead of only a rendered pose: direct
     * damage, a monster status, a knight status or the Angelic Aura shield.
     */
    public static List<Case> sprites(Path content, boolean full) throws UncheckedIOException {
        try {
            var all = list(Yaml.read(content.resolve("town/sprites.yml")).get("sprites"), "sprites");
            var defs = new LinkedHashMap<String, Map<String, Object>>();
            for (Object raw : all) {
                var def = map(raw, "sprite");
                defs.put(String.valueOf(def.get("config")), def);
            }
            var fires = FireCatalog.load(content.resolve("_internal/pet-fires.json.gz"));
            var cases = new ArrayList<Case>();
            for (var entry : defs.entrySet()) {
                String config = entry.getKey();
                boolean base = !config.contains(",");
                if (!base && !full) continue;
                var skills = list(entry.getValue().get("skills"), "sprite skills " + config);
                for (int skill = 1; skill <= skills.size(); skill++) {
                    String id = "sprite-" + slug(config) + "-skill-" + skill;
                    var data = new LinkedHashMap<String, Object>();
                    data.put("config", config);
                    data.put("skill", skill);
                    var skillData = map(skills.get(skill - 1), "sprite skill " + config + " " + skill);
                    String attack = String.valueOf(
                            list(skillData.get("attacks"), "sprite attacks").get(0));
                    var fire = fires.find(attack + "|0|0|NORMAL", KnightCombat.NORMAL);
                    String skip = null;
                    if (fire == null) skip = "No exported sprite fire graph for " + attack;
                    else {
                        var effect = classifySprite(fire);
                        data.put("attack", attack);
                        data.put("effect", effect.kind());
                        if (effect.condition() != null) data.put("condition", effect.condition());
                        // A stock status roll can miss; carry the authored chance (and the number
                        // of status applications found in the graph) so the probe can retry.
                        if (effect.chance() < 1) {
                            data.put("chance", (float) effect.chance());
                            data.put("rolls", Math.max(1, effect.rolls()));
                        }
                    }
                    cases.add(new Case(id, "sprites", "sprite", config + " skill " + skill, data, skip));
                }
            }
            return cases;
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /** What a sprite skill's stock fire graph does, so the probe can require a real result. */
    private record SpriteEffect(String kind, String condition, double chance, int rolls) {}

    private static SpriteEffect classifySprite(FireCatalog.AttackFire attack) {
        var scan = new SpriteScan();
        for (var ref : attack.fireRefs()) scan.walk(ref.action());
        if (scan.shield) return new SpriteEffect("shield", null, 1, 0);
        if (scan.heal) return new SpriteEffect("heal", null, 1, 0);
        if (scan.selfStatus != null) return new SpriteEffect("self-status", scan.selfStatus, 1, 0);
        if (scan.status != null) return new SpriteEffect("status", scan.status, scan.chance, Math.max(1, scan.rolls));
        if (scan.damage) return new SpriteEffect("damage", null, 1, 0);
        return new SpriteEffect("none", null, 1, 0);
    }

    /** Walks every action, including the detonation and timers of emitted projectiles. */
    private static final class SpriteScan {
        boolean shield, heal, damage;
        String selfStatus, status;
        double chance = 1;
        int rolls;

        void walk(FireCatalog.Action action) {
            if (action == null) return;
            switch (action.kind()) {
                case START_SPRITE_SHIELD -> shield = true;
                case HEAL -> heal = true;
                case APPLY_STATUS -> {
                    if (selfStatus == null
                            && action.config() != null
                            && action.config().arguments().get("reference")
                                    instanceof org.tortodrone.core.character.StarterCatalog.Model model)
                        selfStatus = model.name();
                }
                case DAMAGE_REGION, DAMAGE_TARGET -> {
                    String condition = statusCondition(action.config());
                    if (condition != null) {
                        if (status == null) status = condition;
                        rolls++;
                        chance = Math.min(chance, statusChance(action.config()));
                    } else damage = true;
                }
                default -> {}
            }
            for (var child : action.children()) walk(child);
            var actor = action.actor();
            if (actor != null) {
                walk(actor.detonation());
                for (var timer : actor.timers()) walk(timer.action());
            }
        }
    }

    /**
     * The status a {@code DamageConfig$Status} applies, or null for ordinary damage. A compound
     * that carries only status parts (Caustic Quills' quill + poison) is a status effect; one with
     * a real damage part (Firebolt's sword hit) stays a damage effect even if it also rolls a status.
     */
    private static String statusCondition(org.tortodrone.core.character.StarterCatalog.Model model) {
        if (model == null) return null;
        if (!(model.arguments().get("damage") instanceof FireCatalog.DataValue damage)) return null;
        if (damage.type().endsWith("$Compound")) {
            Object raw = org.tortodrone.core.world.SceneDamage.field(damage, "damages");
            if (!(raw instanceof FireCatalog.ListValue list) || list.values().isEmpty()) return null;
            for (Object child : list.values())
                if (!(child instanceof FireCatalog.DataValue part)
                        || !part.type().endsWith("$Status")) return null;
            return statusConditionOf(list.values().getFirst());
        }
        if (!damage.type().endsWith("$Status")) return null;
        return statusConditionOf(damage);
    }

    private static String statusConditionOf(Object raw) {
        if (!(raw instanceof FireCatalog.DataValue damage)) return "status";
        String name = "status";
        for (var field : damage.fields())
            if (field.name().equals("statusCondition")
                    && field.value() instanceof org.tortodrone.core.character.StarterCatalog.Model ref)
                name = ref.name();
        // A depth-scaled status resolves to its depth-0 condition at this scene's depth.
        for (var field : damage.fields())
            if (field.name().equals("statusData")
                    && field.value() instanceof FireCatalog.DataValue data
                    && data.type().endsWith("$DepthScaled")) {
                Object conditions = org.tortodrone.core.world.SceneDamage.field(data, "conditions");
                if (conditions instanceof FireCatalog.ListValue list)
                    for (Object child : list.values()) {
                        Object condition = org.tortodrone.core.world.SceneDamage.field(child, "statusCondition");
                        if (condition instanceof org.tortodrone.core.character.StarterCatalog.Model ref)
                            return ref.name();
                        break;
                    }
            }
        return name;
    }

    /** The authored roll chance of the status a {@code DamageConfig$Status} applies; 1 when absent. */
    private static double statusChance(org.tortodrone.core.character.StarterCatalog.Model model) {
        if (model == null) return 1;
        if (!(model.arguments().get("damage") instanceof FireCatalog.DataValue damage)) return 1;
        if (damage.type().endsWith("$Compound")) {
            Object raw = org.tortodrone.core.world.SceneDamage.field(damage, "damages");
            if (!(raw instanceof FireCatalog.ListValue list) || list.values().isEmpty()) return 1;
            return statusChanceOf(list.values().getFirst());
        }
        if (!damage.type().endsWith("$Status")) return 1;
        return statusChanceOf(damage);
    }

    private static double statusChanceOf(Object raw) {
        if (!(raw instanceof FireCatalog.DataValue damage)) return 1;
        for (var field : damage.fields())
            if (field.name().equals("statusCondition")
                    && field.value() instanceof org.tortodrone.core.character.StarterCatalog.Model ref) {
                if (ref.arguments().get("Chance") instanceof Number chance) return chance.doubleValue();
                break;
            }
        for (var field : damage.fields())
            if (field.name().equals("statusData") && field.value() instanceof FireCatalog.DataValue data) {
                Object chance = org.tortodrone.core.world.SceneDamage.field(data, "chance");
                if (chance instanceof Number number) return number.doubleValue();
                if (data.type().endsWith("$DepthScaled")) {
                    Object conditions = org.tortodrone.core.world.SceneDamage.field(data, "conditions");
                    if (conditions instanceof FireCatalog.ListValue list)
                        for (Object child : list.values()) {
                            Object condition = org.tortodrone.core.world.SceneDamage.field(child, "statusCondition");
                            if (condition instanceof org.tortodrone.core.character.StarterCatalog.Model ref) {
                                if (ref.arguments().get("Chance") instanceof Number number) return number.doubleValue();
                            }
                            break;
                        }
                }
            }
        return 1;
    }

    /** A deterministic canonical representation of a combat block: maps sorted by key. */
    private static String signature(Object value) {
        var out = new StringBuilder();
        canonical(value, out);
        return out.toString();
    }

    private static void canonical(Object value, StringBuilder out) {
        if (value instanceof Map<?, ?> map) {
            out.append('{');
            var keys = new ArrayList<String>();
            for (Object key : map.keySet()) keys.add(String.valueOf(key));
            Collections.sort(keys);
            for (String key : keys) {
                out.append(quote(key)).append(':');
                canonical(map.get(key), out);
                out.append(',');
            }
            out.append('}');
        } else if (value instanceof List<?> list) {
            out.append('[');
            for (Object element : list) {
                canonical(element, out);
                out.append(',');
            }
            out.append(']');
        } else if (value instanceof Number number) out.append(number);
        else if (value instanceof Boolean bool) out.append(bool);
        else out.append(quote(String.valueOf(value)));
    }

    private static String quote(String value) {
        try {
            return Json.stringify(value);
        } catch (IOException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static String slug(String value) {
        return value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
    }

    private static String text(Map<String, Object> map, String key) {
        return String.valueOf(map.getOrDefault(key, ""));
    }

    private static int integer(Object value, int fallback) {
        return value instanceof Number number ? number.intValue() : fallback;
    }

    private static int integer(Map<String, Object> map, String key) {
        return integer(map.get(key), 0);
    }

    private static float number(Map<String, Object> map, String key) {
        Object value = map.get(key);
        return value instanceof Number number ? number.floatValue() : 0f;
    }

    /**
     * Configs the installed client cannot resolve. They stay in the pinned catalogue (so item
     * hashes hold) but the server refuses to grant them, so a case must never pick one.
     */
    private static Set<String> legacyConfigs(Path content) throws IOException {
        Path file = content.resolve("_internal/provenance/legacy-items.txt");
        var legacy = new LinkedHashSet<String>();
        for (String line : Files.readAllLines(file)) {
            String value = line.strip();
            if (!value.isEmpty() && !value.startsWith("#")) legacy.add(value);
        }
        return legacy;
    }

    private static Map<String, Object> map(Object value, String where) throws IOException {
        if (!(value instanceof Map<?, ?> raw)) throw new IOException(where + " must be a mapping");
        var result = new LinkedHashMap<String, Object>();
        for (var entry : raw.entrySet())
            if (entry.getKey() instanceof String key) result.put(key, entry.getValue());
            else throw new IOException(where + " has a non-string key");
        return result;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> list(Object value, String where) throws IOException {
        if (!(value instanceof List<?> raw)) throw new IOException(where + " must be a list");
        return new ArrayList<>(raw);
    }

    /** Thrown when committed content cannot be read; the probe turns it into a failed run. */
    public static final class UncheckedIOException extends RuntimeException {
        public UncheckedIOException(IOException cause) {
            super(cause);
        }
    }
}
