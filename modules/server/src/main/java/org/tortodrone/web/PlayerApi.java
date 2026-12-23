package org.tortodrone.web;

import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.Semaphore;
import org.tortodrone.account.AccountStore;
import org.tortodrone.account.Passwords;
import org.tortodrone.character.CharacterStore;
import org.tortodrone.core.character.ItemCatalog;
import org.tortodrone.core.character.Knight;
import org.tortodrone.core.character.SlotUpgrades;
import org.tortodrone.core.character.WorldProfile;
import org.tortodrone.core.town.SpriteRules;
import org.tortodrone.core.town.TownCatalog;
import org.tortodrone.core.town.TownState;
import org.tortodrone.resources.PresentationCatalog;
import org.tortodrone.server.ServerControl;

/**
 * Player portal API under {@code /api/}.
 *
 * <p>Uses game accounts ({@link AccountStore}), separate player cookies/sessions and separate
 * rate-limit buckets. Every authenticated route derives the target account strictly from the
 * verified session, never from request parameters, and never returns admin view objects.
 */
final class PlayerApi {
    private static final List<Integer> EQUIPMENT_ORDER = List.of(6, 7, 8, 9, 0, 1, 2, 3, 4, 15, 10, 11);
    private static final Map<Integer, String> SLOT_NAMES = Map.ofEntries(
            Map.entry(0, "Helmet"),
            Map.entry(1, "Armor"),
            Map.entry(2, "Shield"),
            Map.entry(3, "Helm costume"),
            Map.entry(4, "Armor costume"),
            Map.entry(6, "Weapon 1"),
            Map.entry(7, "Weapon 2"),
            Map.entry(8, "Weapon 3"),
            Map.entry(9, "Weapon 4"),
            Map.entry(10, "Trinket 1"),
            Map.entry(11, "Trinket 2"),
            Map.entry(12, "Dungeon"),
            Map.entry(14, "PvP Shield"),
            Map.entry(15, "Shield costume"));

    private final WebSecurity security;
    private final AccountStore accounts;
    private final ServerControl control;
    private final PresentationCatalog presentation;
    private final Semaphore authConcurrency = new Semaphore(4);

    PlayerApi(WebSecurity security, AdminService service) {
        this.security = security;
        this.accounts = service.accounts();
        this.control = service.control();
        this.presentation = service.presentation();
    }

    void handle(HttpExchange e, String route, boolean post, AdminService.Input p, String remoteAddress)
            throws IOException {
        if (route.equals("register") && post) {
            register(e, p, remoteAddress);
            return;
        }
        if (route.equals("login") && post) {
            login(e, p, remoteAddress);
            return;
        }
        var session = security.playerSession(e, accounts);
        if (session == null) {
            AdminHandler.send(e, 401, Map.of("error", "Sign in required"));
            return;
        }
        if (post && !WebSecurity.equal(session.csrf(), e.getRequestHeaders().getFirst("X-CSRF-Token"))) {
            AdminHandler.send(e, 403, Map.of("error", "CSRF validation failed"));
            return;
        }
        if (route.equals("session") && !post) {
            boolean gm = accounts.isGameMaster(session.account().id());
            AdminHandler.send(e, 200, sessionPayload(session, gm));
            return;
        }
        if (route.equals("logout") && post) {
            security.logoutPlayer(session);
            security.playerCookie(e, null);
            AdminHandler.send(e, 200, Map.of("ok", true));
            return;
        }
        if (route.equals("password") && post) {
            changePassword(e, session, p, remoteAddress);
            return;
        }
        if (route.equals("characters") && !post) {
            AdminHandler.send(e, 200, characters(session.account()));
            return;
        }
        if (route.equals("character") && !post) {
            AdminHandler.send(e, 200, characterDetail(session.account(), p.text("name")));
            return;
        }
        if (route.equals("character-delete") && post) {
            deleteCharacter(e, session, p);
            return;
        }
        AdminHandler.send(e, 404, Map.of("error", "Unknown resource"));
    }

    private void register(HttpExchange e, AdminService.Input p, String remoteAddress) throws IOException {
        if (!security.allowPlayerRegister(remoteAddress) || !authConcurrency.tryAcquire()) {
            AdminHandler.send(e, 429, Map.of("error", "Registration rate limit; wait one minute"));
            return;
        }
        try {
            String username = p.text("username");
            String passwordText = p.text("password");
            if (!passwordText.equals(p.text("passwordConfirmation"))) {
                AdminHandler.send(e, 400, Map.of("error", "Passwords do not match"));
                return;
            }
            char[] password = passwordText.toCharArray();
            try {
                accounts.create(username, password, false);
            } catch (IOException refused) {
                sendAccountError(e, refused);
                return;
            } finally {
                Arrays.fill(password, '\0');
            }
            var created = accounts.account(username, -1);
            if (created == null) {
                AdminHandler.send(e, 500, Map.of("error", "Account registration unavailable"));
                return;
            }
            var old = security.playerSession(e, accounts);
            if (old != null) security.logoutPlayer(old);
            var session = security.startPlayerSession(created);
            security.playerCookie(e, session);
            AdminHandler.send(e, 200, sessionPayload(session, false));
        } finally {
            authConcurrency.release();
        }
    }

    private void login(HttpExchange e, AdminService.Input p, String remoteAddress) throws IOException {
        if (!security.allowPlayerLogin(remoteAddress) || !authConcurrency.tryAcquire()) {
            AdminHandler.send(e, 429, Map.of("error", "Login rate limit; wait one minute"));
            return;
        }
        try {
            String username = p.text("username");
            char[] password = p.text("password").toCharArray();
            if (password.length > 128) {
                Arrays.fill(password, '\0');
                AdminHandler.send(e, 400, Map.of("error", "Invalid request fields"));
                return;
            }
            AccountStore.Account authenticated;
            try {
                char[] hash = Passwords.transform(password);
                try {
                    authenticated = accounts.login(username, hash).account();
                } finally {
                    Arrays.fill(hash, '\0');
                }
            } finally {
                Arrays.fill(password, '\0');
            }
            if (authenticated == null) {
                AdminHandler.send(e, 401, Map.of("error", "Invalid credentials"));
                return;
            }
            var old = security.playerSession(e, accounts);
            if (old != null) security.logoutPlayer(old);
            var session = security.startPlayerSession(authenticated);
            security.playerCookie(e, session);
            AdminHandler.send(e, 200, sessionPayload(session, authenticated.gameMaster()));
        } finally {
            authConcurrency.release();
        }
    }

    private void changePassword(
            HttpExchange e, WebSecurity.PlayerSession session, AdminService.Input p, String remoteAddress)
            throws IOException {
        if (!security.allowPlayerLogin(remoteAddress) || !authConcurrency.tryAcquire()) {
            AdminHandler.send(e, 429, Map.of("error", "Password change rate limit; wait one minute"));
            return;
        }
        try {
            String nextText = p.text("password");
            if (!nextText.equals(p.text("passwordConfirmation"))) {
                AdminHandler.send(e, 400, Map.of("error", "Passwords do not match"));
                return;
            }
            char[] current = p.text("currentPassword").toCharArray();
            if (current.length > 128) {
                Arrays.fill(current, '\0');
                AdminHandler.send(e, 400, Map.of("error", "Invalid request fields"));
                return;
            }
            boolean currentValid;
            try {
                char[] hash = Passwords.transform(current);
                try {
                    var verified =
                            accounts.login(session.account().username(), hash).account();
                    currentValid = verified != null
                            && verified.id() == session.account().id();
                } finally {
                    Arrays.fill(hash, '\0');
                }
            } finally {
                Arrays.fill(current, '\0');
            }
            if (!currentValid) {
                AdminHandler.send(e, 403, Map.of("error", "Current password is incorrect"));
                return;
            }
            char[] next = nextText.toCharArray();
            try {
                accounts.setPassword(
                        session.account().username(), next, session.account().id());
            } catch (IOException refused) {
                sendAccountError(e, refused);
                return;
            } finally {
                Arrays.fill(next, '\0');
            }
            var updated = accounts.account(
                    session.account().username(), session.account().id());
            if (updated == null) {
                security.logoutPlayer(session);
                security.playerCookie(e, null);
                AdminHandler.send(e, 401, Map.of("error", "Sign in required"));
                return;
            }
            var reissued = security.reissuePlayerSession(session, updated);
            security.playerCookie(e, reissued);
            AdminHandler.send(e, 200, sessionPayload(reissued, updated.gameMaster()));
        } finally {
            authConcurrency.release();
        }
    }

    private void deleteCharacter(HttpExchange e, WebSecurity.PlayerSession session, AdminService.Input p)
            throws IOException {
        String name = p.text("name");
        String confirmation = p.text("nameConfirmation");
        if (name.isEmpty() || !name.equals(confirmation)) {
            AdminHandler.send(e, 400, Map.of("error", "Knight name confirmation required"));
            return;
        }
        String username = session.account().username();
        Knight target = accounts.knights(username).stream()
                .filter(k -> k.name().equals(name))
                .findFirst()
                .orElse(null);
        if (target == null) {
            AdminHandler.send(e, 404, Map.of("error", "No such knight"));
            return;
        }
        var profile = accounts.worldProfile(username, target.name());
        if (profile.accountId() != session.account().id()) {
            AdminHandler.send(e, 404, Map.of("error", "No such knight"));
            return;
        }
        accounts.deleteKnight(username, target.name(), session.account().id(), profile.worldId());
        var updated = accounts.account(username, session.account().id());
        if (updated == null) {
            security.logoutPlayer(session);
            security.playerCookie(e, null);
            AdminHandler.send(e, 401, Map.of("error", "Sign in required"));
            return;
        }
        var reissued = security.reissuePlayerSession(session, updated);
        security.playerCookie(e, reissued);
        AdminHandler.send(e, 200, Map.of("ok", true, "session", sessionPayload(reissued, updated.gameMaster())));
    }

    private Map<String, Object> characters(AccountStore.Account account) throws IOException {
        var online = control.sessions().snapshots();
        var cards = new ArrayList<Map<String, Object>>();
        for (var knight : accounts.knights(account.username())) {
            var profile = accounts.worldProfile(account.username(), knight.name());
            boolean isOnline = online.stream()
                    .anyMatch(s -> Objects.equals(s.accountId(), account.id())
                            && Objects.equals(s.knightId(), profile.worldId()));
            var bySlot = new HashMap<Integer, WorldProfile.Item>();
            for (var item : profile.items()) if (item.equippedSlot() != null) bySlot.put(item.equippedSlot(), item);
            var equipped = new ArrayList<Map<String, Object>>();
            for (int slot : EQUIPMENT_ORDER) {
                var item = bySlot.get(slot);
                if (item != null) equipped.add(equippedSummary(slot, item));
            }
            var card = new LinkedHashMap<String, Object>();
            card.put("id", knight.id());
            card.put("name", knight.name());
            card.put("rank", profile.progress().rank());
            card.put("subrank", profile.progress().subrank());
            card.put("prestige", profile.progress().prestige());
            card.put("online", isOnline);
            card.put("createdAt", knight.createdAt());
            card.put("equipped", List.copyOf(equipped));
            cards.add(Map.copyOf(card));
        }
        return Map.of("maxSlots", CharacterStore.MAX_KNIGHTS, "characters", List.copyOf(cards));
    }

    private Map<String, Object> characterDetail(AccountStore.Account account, String requestedName) throws IOException {
        if (requestedName.isEmpty()) throw new IllegalArgumentException("Unknown resource");
        String username = account.username();
        Knight target = accounts.knights(username).stream()
                .filter(k -> k.name().equalsIgnoreCase(requestedName))
                .findFirst()
                .orElse(null);
        if (target == null) throw new IllegalArgumentException("Unknown resource");
        var profile = accounts.worldProfile(username, target.name());
        if (profile.accountId() != account.id()) throw new IllegalArgumentException("Unknown resource");
        boolean isOnline = control.sessions().snapshots().stream()
                .anyMatch(s ->
                        Objects.equals(s.accountId(), account.id()) && Objects.equals(s.knightId(), profile.worldId()));
        var unlocked = java.util.stream.IntStream.range(0, 16)
                .filter(i -> SlotUpgrades.unlocked(profile, i))
                .boxed()
                .toList();
        var bySlot = new HashMap<Integer, WorldProfile.Item>();
        var byId = new HashMap<Long, WorldProfile.Item>();
        for (var item : profile.items()) {
            byId.put(item.id(), item);
            if (item.equippedSlot() != null) bySlot.put(item.equippedSlot(), item);
        }
        var slotOrder = new LinkedHashSet<Integer>(EQUIPMENT_ORDER);
        slotOrder.addAll(bySlot.keySet());
        var equipment = new ArrayList<Map<String, Object>>();
        for (int slot : slotOrder) {
            var entry = new LinkedHashMap<String, Object>();
            entry.put("slot", slot);
            entry.put("slotName", slotName(slot));
            entry.put("unlocked", unlocked.contains(slot));
            var item = bySlot.get(slot);
            if (item != null) entry.put("item", itemDetail(item));
            equipment.add(entry);
        }
        var spritesById = new HashMap<Integer, TownState.Sprite>();
        for (var sp : profile.town().sprites()) spritesById.put(sp.id(), sp);
        var harnessesById = new HashMap<Long, TownState.Harness>();
        for (var h : profile.town().harnesses()) harnessesById.put(h.id(), h);
        var loadouts = new ArrayList<Map<String, Object>>();
        for (var loadout : profile.town().loadouts()) {
            var resolved = new ArrayList<Map<String, Object>>();
            var eq = loadout.equipment();
            for (int slot = 0; slot < eq.size(); slot++) {
                long id = eq.get(slot);
                if (id <= 0) continue;
                var item = byId.get(id);
                if (item != null) resolved.add(equippedSummary(slot, item));
            }
            var row = new LinkedHashMap<String, Object>();
            row.put("name", loadout.name() == null || loadout.name().isBlank() ? "Untitled loadout" : loadout.name());
            row.put("pvp", loadout.pvp());
            var sp = spritesById.get(loadout.sprite());
            if (sp != null) {
                row.put("sprite", sp.name() == null || sp.name().isBlank() ? sp.config() : sp.name());
                row.put("spriteConfig", sp.config());
                row.put("spriteIconTier", spriteTier(sp.level()));
            }
            var harness = harnessesById.get(loadout.harness());
            if (harness != null) row.put("harness", harness.config());
            row.put("items", List.copyOf(resolved));
            loadouts.add(row);
        }
        var equippedSprite = profile.town().equippedSprite();
        var sprites = new ArrayList<Map<String, Object>>();
        var rules = accounts.townRules();
        var harnesses = new HashMap<Long, String>();
        for (var harness : profile.town().harnesses()) harnesses.put(harness.id(), harness.config());
        long now = System.currentTimeMillis();
        for (var sprite : profile.town().sprites()) {
            var row = new LinkedHashMap<String, Object>();
            row.put("id", sprite.id());
            row.put("config", sprite.config());
            row.put(
                    "name",
                    sprite.name() == null || sprite.name().isBlank() ? fallbackName(sprite.config()) : sprite.name());
            row.put("level", sprite.level() + 1);
            row.put("heat", sprite.heat());
            row.put("iconTier", spriteTier(sprite.level()));
            row.put("equipped", sprite.id() == equippedSprite);
            // The base harness is implicit: session and scene resolve an unknown harness
            // this way, so the card never claims a Sprite runs without one.
            row.put("harness", harnesses.getOrDefault(sprite.harness(), "Iron Harness"));
            row.put("perk", perkName(rules, sprite.perk()));
            row.put("perkIcon", perkIcon(rules, sprite.perk()));
            row.put("appetite", SpriteRules.appetite(sprite.lastFull(), now));
            row.put("appetitePoints", SpriteRules.appetitePoints(sprite.lastFull(), now));
            row.put("appetiteReturnsAt", SpriteRules.fedAt(sprite.lastFull(), now));
            row.put("skills", spriteSkills(rules, sprite));
            sprites.add(row);
        }
        var inventory = profile.items().stream().map(this::itemDetail).toList();
        var detail = new LinkedHashMap<String, Object>();
        detail.put("name", target.name());
        detail.put("rank", profile.progress().rank());
        detail.put("subrank", profile.progress().subrank());
        detail.put("prestige", profile.progress().prestige());
        detail.put("crowns", profile.crowns());
        detail.put("energy", profile.energy());
        detail.put("guild", guildName(profile.worldId()));
        detail.put("online", isOnline);
        detail.put("createdAt", target.createdAt());
        detail.put("unlockedSlots", unlocked);
        detail.put("equipment", List.copyOf(equipment));
        detail.put("sprites", List.copyOf(sprites));
        detail.put("loadouts", List.copyOf(loadouts));
        detail.put("inventory", inventory);
        return detail;
    }

    /** The guild a knight currently belongs to, or an empty label when it belongs to none. */
    private String guildName(int worldId) throws IOException {
        var guild = accounts.guilds().guildOf(worldId);
        return guild == null || guild.name() == null ? "" : guild.name();
    }

    /** Native BattleSprite.ad selects icon1 below 14, icon2 below 49, then icon3. */
    private static int spriteTier(int level) {
        return level < 14 ? 1 : level < 49 ? 2 : 3;
    }

    /** The selected perk's client label, or an empty label when the Sprite has none. */
    private String perkName(TownCatalog rules, Integer perk) {
        if (perk == null || perk < 0 || perk >= rules.perks().size()) return "";
        return presentation.perk(rules.perks().get(perk).name());
    }

    /** The selected perk's client art basename, or an empty key when the Sprite has none. */
    private static String perkIcon(TownCatalog rules, Integer perk) {
        if (perk == null || perk < 0 || perk >= rules.perks().size()) return "";
        return rules.perks().get(perk).icon();
    }

    /** The Sprite's abilities with the client's own upgrade and ultimate labels. */
    private List<Map<String, Object>> spriteSkills(TownCatalog rules, TownState.Sprite sprite) {
        var definition = rules.sprite(sprite.config());
        var display = presentation.sprites().get(sprite.config());
        var shown = display instanceof Map<?, ?> map && map.get("skills") instanceof List<?> list ? list : List.of();
        int count = Math.max(
                shown.size(),
                Math.min(3, definition == null ? 0 : definition.skills().size()));
        var skills = new ArrayList<Map<String, Object>>(count);
        for (int index = 0; index < count; index++) {
            var labels = shown.size() > index && shown.get(index) instanceof Map<?, ?> map ? map : Map.of();
            var row = new LinkedHashMap<String, Object>();
            row.put("name", label(labels.get("name"), "Skill " + (index + 1)));
            row.put("unlocked", SpriteRules.unlocked(sprite.level(), index));
            var upgrades = labels.get("upgrades") instanceof List<?> list ? list : List.of();
            var powers = new ArrayList<Map<String, Object>>(3);
            for (int rank = 0; rank < 3; rank++) {
                var power = new LinkedHashMap<String, Object>();
                power.put("name", label(upgrades.size() > rank ? upgrades.get(rank) : null, "Upgrade " + (rank + 1)));
                int at = index * 3 + rank;
                power.put("rank", sprite.powers().size() > at ? sprite.powers().get(at) : 0);
                powers.add(power);
            }
            row.put("upgrades", powers);
            var ultimates = labels.get("ultimates") instanceof List<?> list ? list : List.of();
            var choices = new ArrayList<Map<String, Object>>(2);
            for (int choice = 0; choice < 2; choice++) {
                var ultimate = new LinkedHashMap<String, Object>();
                ultimate.put(
                        "name",
                        label(
                                ultimates.size() > choice ? ultimates.get(choice) : null,
                                "Ultimate " + (char) ('A' + choice)));
                ultimate.put("unlocked", SpriteRules.ultimate(sprite.level(), index));
                int selected =
                        sprite.ultimates().size() > index ? sprite.ultimates().get(index) : 0;
                ultimate.put("selected", selected == choice + 1);
                choices.add(ultimate);
            }
            row.put("ultimates", choices);
            skills.add(row);
        }
        return skills;
    }

    private static String label(Object value, String fallback) {
        return value == null || value.toString().isBlank() ? fallback : value.toString();
    }

    private Map<String, Object> equippedSummary(int slot, WorldProfile.Item item) {
        ItemCatalog.Entry def = accounts.catalog().find(item.config());
        var map = new LinkedHashMap<String, Object>();
        map.put("slot", slot);
        map.put("slotName", slotName(slot));
        map.put("config", item.config());
        map.put(
                "name",
                def == null ? fallbackName(item.config()) : accounts.catalog().displayName(def));
        map.put("category", def == null ? "" : accounts.catalog().category(def));
        map.put("rarity", def == null ? 0 : def.rarity());
        map.put("level", item.level() + 1);
        return map;
    }

    private Map<String, Object> itemDetail(WorldProfile.Item item) {
        ItemCatalog.Entry def = accounts.catalog().find(item.config());
        var gear = accounts.townRules().gear().gear(item.config());
        var variants = new ArrayList<String>();
        for (var v : item.variants()) {
            var info = presentation.variant(v.name());
            Object label = info == null ? null : info.get("label");
            variants.add(label instanceof String s && !s.isBlank() ? s : fallbackName(v.name()));
        }
        var accessories = new ArrayList<String>();
        if (item.accessory() != null && !item.accessory().isBlank()) accessories.add(fallbackName(item.accessory()));
        for (var extra : item.additionalAccessories())
            if (extra != null && !extra.isBlank()) accessories.add(fallbackName(extra));
        var map = new LinkedHashMap<String, Object>();
        map.put("id", Long.toString(item.id()));
        map.put("config", item.config());
        map.put(
                "name",
                def == null ? fallbackName(item.config()) : accounts.catalog().displayName(def));
        map.put("category", def == null ? "" : accounts.catalog().category(def));
        map.put("subcategory", def == null ? "" : accounts.catalog().subcategory(def));
        map.put("rarity", def == null ? 0 : def.rarity());
        map.put("count", item.count());
        map.put("level", item.level() + 1);
        map.put("heatProgress", item.heatProgress());
        map.put("levels", gear == null ? 1 : Math.max(1, gear.levels()));
        map.put("progression", gear != null);
        map.put("bound", item.bound());
        if (item.equippedSlot() != null) {
            map.put("equippedSlot", item.equippedSlot());
            map.put("equippedSlotName", slotName(item.equippedSlot()));
        }
        if (!variants.isEmpty()) map.put("variants", List.copyOf(variants));
        if (!accessories.isEmpty()) map.put("accessories", List.copyOf(accessories));
        if (item.expiresAt() != null) map.put("expiresAt", item.expiresAt());
        return map;
    }

    private Map<String, Object> sessionPayload(WebSecurity.PlayerSession session, boolean gameMaster) {
        var payload = new LinkedHashMap<String, Object>();
        payload.put("username", session.account().username());
        payload.put("gameMaster", gameMaster);
        payload.put("csrf", session.csrf());
        payload.put("expires", session.expires());
        if (gameMaster) payload.put("adminUrl", security.adminPrefix());
        return payload;
    }

    private static void sendAccountError(HttpExchange e, IOException refused) throws IOException {
        String message = refused.getMessage();
        if (message == null) {
            AdminHandler.send(e, 409, Map.of("error", "Account operation refused"));
            return;
        }
        switch (message) {
            case "Usernames need 3–32 ASCII characters: start with a letter, then letters, digits, underscores or hyphens",
                    "Passwords need 8-128 characters",
                    "Password contains control characters" -> AdminHandler.send(e, 400, Map.of("error", message));
            case "Account already exists", "Account limit reached" ->
                AdminHandler.send(e, 409, Map.of("error", message));
            default -> AdminHandler.send(e, 409, Map.of("error", "Account operation refused"));
        }
    }

    private static String slotName(int slot) {
        return SLOT_NAMES.getOrDefault(slot, "Slot " + slot);
    }

    private static String fallbackName(String config) {
        if (config == null) return "";
        int slash = config.lastIndexOf('/');
        return slash >= 0 ? config.substring(slash + 1) : config;
    }
}
