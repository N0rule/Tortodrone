package org.tortodrone.web;

import static org.tortodrone.support.TestWire.check;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.tortodrone.account.AccountStore;
import org.tortodrone.character.*;
import org.tortodrone.core.ContentFiles;
import org.tortodrone.core.Json;
import org.tortodrone.core.character.Knight;
import org.tortodrone.core.character.WorldProfile;
import org.tortodrone.core.config.ServerSettings;
import org.tortodrone.resources.*;
import org.tortodrone.server.*;
import org.tortodrone.storage.*;

/** Domain adapter parity with ownership, stale-revision and transactional failure assertions. */
public final class WebAdminServiceTest {
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("tortodrone-web-service-");
        try {
            var content = ContentManager.load(Path.of("."));
            Path data = root.resolve("data");
            try (var accounts = new AccountStore(data, false, content.items(), content.town());
                    var log = new ServerLog(data.resolve("logs"));
                    var service = new AdminService(accounts, new ServerControl("fixture", data), log, root, content)) {
                write(service, "account-create", "username", "Alice", "password", "alice-password", "gm", true);
                int account = accounts.list().getFirst().id();
                var db = new Database(data, false);
                new CharacterStore(db, account, "Alice", content.items())
                        .create(new Knight(
                                0,
                                "Alice-Knight",
                                "Gear/Helm/Spiral Sallet (Blue)",
                                "Gear/Armor/Spiral Culet (Blue)",
                                null,
                                null,
                                "Blue",
                                1,
                                2,
                                0,
                                0));
                var profile = accounts.worldProfile("Alice", "Alice-Knight");
                var base = new HashMap<String, String>(Map.of(
                        "username",
                        "Alice",
                        "knight",
                        "Alice-Knight",
                        "accountId",
                        "" + account,
                        "worldId",
                        "" + profile.worldId()));
                var currency = new HashMap<>(base);
                currency.putAll(Map.of(
                        "currency",
                        "CROWNS",
                        "operation",
                        "set",
                        "amount",
                        "300",
                        "revision",
                        "" + profile.revision()));
                service.write("knight-currency", input("knight-currency", currency));
                check(accounts.worldProfile("Alice", "Alice-Knight").crowns() == 300, "Web currency service");
                refused(() -> service.write("knight-currency", input("knight-currency", currency)));
                var wrong = new HashMap<>(currency);
                wrong.put("worldId", "99999");
                refused(() -> service.write("knight-currency", input("knight-currency", wrong)));
                check(accounts.worldProfile("Alice", "Alice-Knight").crowns() == 300, "ownership refusal rolls back");
                var progress = new HashMap<>(base);
                progress.putAll(Map.of(
                        "rank",
                        "3",
                        "subrank",
                        "2",
                        "prestige",
                        "1200",
                        "revision",
                        "" + accounts.worldProfile("Alice", "Alice-Knight").revision()));
                service.write("knight-progress", input("knight-progress", progress));
                check(accounts.worldProfile("Alice", "Alice-Knight").progress().prestige() == 1200, "progress edit");
                refused(() -> service.write("knight-progress", input("knight-progress", progress)));
                var view = (AdminViews.KnightView) service.read(
                        "knight-view", new AdminService.Input(Map.of("username", "Alice", "knight", "Alice-Knight")));
                check(
                        view.gameMaster() && !view.online() && view.guild().equals("No guild"),
                        "profile permission, offline state and neutral guild come from authoritative sources");
                check(
                        view.profile().crowns() == 300
                                && view.profile().progress().prestige() == 1200,
                        "profile currency and prestige are exact");
                check(
                        view.profile()
                                .items()
                                .equals(accounts.worldProfile("Alice", "Alice-Knight")
                                        .items()),
                        "inspection preserves owned and equipped distinctions");
                // Guild administration reads the same stored record the console reports.
                db.setCurrency(
                        "Alice", "Alice-Knight", account, -1, org.tortodrone.core.character.Currency.CROWNS, 5_000);
                db.setCurrency(
                        "Alice", "Alice-Knight", account, -1, org.tortodrone.core.character.Currency.ENERGY, 500);
                var guilds = accounts.guilds();
                check(guilds.form(account, 1, 1, "Oracion").profile() != null, "the WebUI fixture formed a guild");
                var guildRows = (List<?>) service.read("guilds", new AdminService.Input(Map.of()));
                var guildRow = (AdminViews.GuildRow) guildRows.getFirst();
                check(
                        guildRows.size() == 1
                                && guildRow.name().equals("Oracion")
                                && guildRow.members() == 1
                                && guildRow.memberLimit() == GuildStore.MAX_MEMBERS
                                && guildRow.expansions().isEmpty(),
                        "the guild listing reports the formed guild, its limit and no expansions");
                var guildDetail = (AdminViews.GuildDetail)
                        service.read("guild", new AdminService.Input(Map.of("name", "oracion", "count", "25")));
                check(
                        guildDetail.guild().id() == guildRow.id()
                                && guildDetail.roster().size() == 1
                                && guildDetail.roster().getFirst().rank().equals("Master")
                                && guildDetail.roster().getFirst().name().equals("Alice-Knight"),
                        "the guild record names the roster through the stored rank byte");
                check(
                        WebJson.encode(guildDetail).contains("\"rankByte\":0"),
                        "the guild record crosses the JSON boundary with its rank byte");
                check(
                        guildDetail.log().entryCount() >= 1
                                && !guildDetail.log().entries().isEmpty(),
                        "the operator log page carries the recorded entries");
                try {
                    service.read("guild", new AdminService.Input(Map.of("name", "Nobody")));
                    throw new AssertionError("an unknown guild was accepted");
                } catch (IllegalArgumentException expected) {
                }
                try {
                    service.read("guild", new AdminService.Input(Map.of("name", "", "count", "25")));
                    throw new AssertionError("a blank guild name was accepted");
                } catch (IllegalArgumentException expected) {
                }
                var page = (AdminViews.ItemPage) service.read(
                        "catalogue", new AdminService.Input(Map.of("search", "Gel Drop", "size", "1", "page", "1")));
                check(
                        page.entries().size() == 1
                                && page.total() >= 1
                                && page.entries()
                                        .getFirst()
                                        .name()
                                        .equals(content.items()
                                                .displayName(content.items()
                                                        .find(page.entries()
                                                                .getFirst()
                                                                .config()))),
                        "catalogue pages use authoritative display names");
                var grantablePage = (AdminViews.ItemPage) service.read(
                        "catalogue", new AdminService.Input(Map.of("size", "100", "page", "1", "grantable", "true")));
                check(
                        !grantablePage.entries().isEmpty()
                                && grantablePage.entries().stream().allMatch(AdminViews.Item::grantable)
                                && grantablePage.total()
                                        <= content.items().entries().size(),
                        "a grantable catalogue page only contains grantable items");
                try {
                    service.read("catalogue", new AdminService.Input(Map.of("size", "101")));
                    throw new AssertionError("unbounded catalogue page accepted");
                } catch (IllegalArgumentException expected) {
                }
                var preview =
                        new HashMap<String, String>(Map.of("config", "Material/Gel Drop", "level", "0", "heat", "0"));
                check(
                        WebJson.encode(service.read("item-preview", new AdminService.Input(preview)))
                                .contains("true"),
                        "read-only modifier preview");
                preview.put("level", "1");
                refused(() -> service.read("item-preview", new AdminService.Input(preview)));
                String helmConfig = profile.items().stream()
                        .filter(i -> i.slot() == WorldProfile.Slot.HELM)
                        .findFirst()
                        .orElseThrow()
                        .config();
                var helmDefinition =
                        (AdminViews.Item) service.read("item", new AdminService.Input(Map.of("config", helmConfig)));
                check(
                        helmDefinition.levels()
                                == content.town().gear().gear(helmConfig).levels(),
                        "visual level bounds use the domain progression table");
                var helmPreview =
                        new HashMap<String, String>(Map.of("config", helmConfig, "level", "0", "heat", "0.375"));
                var validPreview = (Map<?, ?>) service.read("item-preview", new AdminService.Input(helmPreview));
                check(
                        validPreview.get("heat").equals(0.375f)
                                && validPreview.get("displayedLevel").equals(1),
                        "precise heat and zero-based level conversion");
                check(
                        validPreview.get("stats").equals(helmDefinition.stats()),
                        "base preview uses the same authoritative stats");
                check(
                        validPreview.get("compatibleVariants").equals(helmDefinition.variants()),
                        "unmodified gear offers every authoritative UV choice");
                helmPreview.put("level", String.valueOf(helmDefinition.levels() - 1));
                refused(() -> service.read("item-preview", new AdminService.Input(helmPreview)));
                helmPreview.put("level", "0");
                if (!helmDefinition.variants().isEmpty()) {
                    String variant = helmDefinition.variants().getFirst();
                    helmPreview.put("variants", variant);
                    var chosenPreview = (Map<?, ?>) service.read("item-preview", new AdminService.Input(helmPreview));
                    var compatible = (List<?>) chosenPreview.get("compatibleVariants");
                    check(compatible.contains(variant), "selected UV remains removable in the picker");
                    for (String candidate : helmDefinition.variants())
                        if (!candidate.equals(variant)) {
                            boolean accepted = true;
                            try {
                                content.town()
                                        .validateVariants(
                                                org.tortodrone.core.town.TownCatalog.itemGroup(
                                                        content.items().find(helmConfig)),
                                                List.of(variant, candidate));
                            } catch (IOException rejected) {
                                accepted = false;
                            }
                            check(
                                    compatible.contains(candidate) == accepted,
                                    "picker compatibility agrees with save validation");
                        }
                    helmPreview.put("variants", variant + "\n" + variant);
                    refused(() -> service.read("item-preview", new AdminService.Input(helmPreview)));
                    preview.put("level", "0");
                    preview.put("variants", variant);
                    refused(() -> service.read("item-preview", new AdminService.Input(preview)));
                }
                var grant = new HashMap<>(base);
                grant.putAll(Map.of(
                        "config",
                        "Material/Gel Drop",
                        "quantity",
                        "3",
                        "level",
                        "0",
                        "heat",
                        "0",
                        "bound",
                        "false",
                        "expireDays",
                        "0"));
                service.write("item-grant", input("item-grant", grant));
                profile = accounts.worldProfile("Alice", "Alice-Knight");
                var gel = profile.items().stream()
                        .filter(i -> i.config().equals("Material/Gel Drop"))
                        .findFirst()
                        .orElseThrow();
                var quantity = new HashMap<>(base);
                quantity.putAll(Map.of("itemId", "" + gel.id(), "quantity", "2", "revision", "" + profile.revision()));
                service.write("item-quantity", input("item-quantity", quantity));
                refused(() -> service.write("item-quantity", input("item-quantity", quantity)));
                quantity.put(
                        "revision",
                        "" + accounts.worldProfile("Alice", "Alice-Knight").revision());
                try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
                    java.util.concurrent.Callable<Boolean> action = () -> {
                        try {
                            service.write("item-quantity", input("item-quantity", quantity));
                            return true;
                        } catch (IOException refused) {
                            return false;
                        }
                    };
                    var results = pool.invokeAll(List.of(action, action));
                    check(
                            results.get(0).get() != results.get(1).get(),
                            "concurrent inventory edits commit exactly once");
                }
                var unchanged = accounts.worldProfile("Alice", "Alice-Knight");
                check(
                        unchanged.items().stream()
                                        .filter(i -> i.id() == gel.id())
                                        .findFirst()
                                        .orElseThrow()
                                        .count()
                                == 2,
                        "stale quantity rejected");
                var modifiers = new HashMap<>(base);
                modifiers.putAll(Map.of(
                        "itemId", "" + gel.id(), "level", "99", "heat", "0", "revision", "" + unchanged.revision()));
                refused(() -> service.write("item-modifiers", input("item-modifiers", modifiers)));
                check(accounts.worldProfile("Alice", "Alice-Knight").equals(unchanged), "invalid modifier rollback");
                var accessory = new HashMap<>(base);
                accessory.putAll(
                        Map.of("itemId", "" + gel.id(), "accessory", "invalid", "revision", "" + unchanged.revision()));
                refused(() -> service.write("item-accessory", input("item-accessory", accessory)));
                check(
                        accounts.worldProfile("Alice", "Alice-Knight").equals(unchanged),
                        "accessory validation rollback");
                var gear = unchanged.items().stream()
                        .filter(i -> i.slot() == WorldProfile.Slot.HELM)
                        .findFirst()
                        .orElseThrow();
                accessory.put("itemId", "" + gear.id());
                accessory.put("accessory", "");
                service.write("item-accessory", input("item-accessory", accessory));
                check(
                        accounts.worldProfile("Alice", "Alice-Knight").revision() > unchanged.revision(),
                        "accessory change publishes revision");
                long rev = accounts.depot().snapshot().revision();
                var offer = new HashMap<String, String>(Map.of(
                        "id",
                        "-1",
                        "config",
                        "Material/Gel Drop",
                        "quantity",
                        "1",
                        "crowns",
                        "20",
                        "energy",
                        "0",
                        "limit",
                        "2",
                        "featured",
                        "true",
                        "enabled",
                        "true",
                        "promotionOnly",
                        "false",
                        "revision",
                        "" + rev));
                var saved = (DepotStore.Snapshot) service.write("depot-save", input("depot-save", offer));
                refused(() -> service.write("depot-save", input("depot-save", offer)));
                check(accounts.depot().snapshot().equals(saved), "stale Depot revision rollback");
                long now = System.currentTimeMillis();
                int offerId = saved.offers().getLast().id();
                write(
                        service,
                        "promotion-create",
                        "revision",
                        saved.revision(),
                        "offerId",
                        offerId,
                        "starts",
                        now - 1000,
                        "ends",
                        now + 3600000,
                        "crowns",
                        10,
                        "energy",
                        0,
                        "featured",
                        true);
                var promo = accounts.depot().promotions().getFirst();
                check(accounts.depot().catalog().offers().getLast().good().price() == 10, "effective promotion");
                write(
                        service,
                        "promotion-cancel",
                        "revision",
                        accounts.depot().snapshot().revision(),
                        "id",
                        promo.id());
                check(accounts.depot().promotions().getFirst().cancelled(), "promotion cancellation");
                write(
                        service,
                        "auction-create",
                        "config",
                        "Material/Gel Drop",
                        "quantity",
                        1,
                        "bid",
                        100,
                        "buy",
                        200,
                        "stock",
                        1,
                        "starts",
                        now + 60000,
                        "expires",
                        now + 3600000);
                var auction = accounts.auctions().overview().getFirst().listing();
                check(auction.availableAt() > now && auction.featured(), "scheduled system auction");
                write(service, "auction-cancel", "id", auction.id());
                check(
                        accounts.auctions().overview().getFirst().listing().cancelled(),
                        "authoritative auction cancellation");
                write(service, "auction-settle");
                check(
                        accounts.auctions().deliveries(auction.id()).isEmpty(),
                        "system cancellation creates no duplicate grants");
                long mailNow = System.currentTimeMillis();
                var mailState = (Map<?, ?>) service.read("mail", new AdminService.Input(Map.of()));
                check(((List<?>) mailState.get("campaigns")).isEmpty(), "mail campaigns start empty");
                var campaign = (MailCampaignStore.Campaign) write(
                        service,
                        "mail-save",
                        "id",
                        0,
                        "revision",
                        0,
                        "starts",
                        mailNow - 1000,
                        "ends",
                        mailNow + 3600000,
                        "sender",
                        6,
                        "subject",
                        "Fixture mailing",
                        "body",
                        "Hello knights",
                        "crowns",
                        5,
                        "energy",
                        1,
                        "items",
                        Json.stringify(List.of(
                                Map.of("config", "Material/Gel Drop", "count", 2, "bound", false, "expireDays", 0))));
                check(
                        campaign.id() > 0
                                && campaign.subject().equals("Fixture mailing")
                                && campaign.gifts().size() == 1,
                        "admin mail campaign save");
                var mailRead = (Map<?, ?>) service.read("mail", new AdminService.Input(Map.of()));
                check(((List<?>) mailRead.get("campaigns")).size() == 1, "admin mail campaign list");
                refused(() -> write(
                        service,
                        "mail-save",
                        "id",
                        campaign.id(),
                        "revision",
                        campaign.updated() - 1,
                        "starts",
                        mailNow,
                        "ends",
                        mailNow + 3600000,
                        "sender",
                        6,
                        "subject",
                        "Stale",
                        "body",
                        "Stale",
                        "crowns",
                        0,
                        "energy",
                        0,
                        "items",
                        "[]"));
                var cancelled = (MailCampaignStore.Campaign)
                        write(service, "mail-cancel", "id", campaign.id(), "revision", campaign.updated());
                check(!cancelled.enabled(), "admin mail campaign cancellation");
                refused(() -> write(service, "mail-cancel", "id", campaign.id(), "revision", campaign.updated()));
                var offline = (Map<?, ?>) write(
                        service,
                        "mail-send",
                        "username",
                        "Alice",
                        "knight",
                        "Alice-Knight",
                        "sender",
                        6,
                        "subject",
                        "Offline gift",
                        "body",
                        "For later",
                        "crowns",
                        3,
                        "energy",
                        1,
                        "items",
                        "[]");
                check(
                        ((Number) offline.get("worldId")).intValue()
                                == accounts.worldProfile("Alice", "Alice-Knight")
                                        .worldId(),
                        "WebUI direct mail resolves an offline knight");
                var welcome = (MailCampaignStore.Welcome) write(
                        service,
                        "mail-welcome-save",
                        "enabled",
                        true,
                        "sender",
                        6,
                        "subject",
                        "Welcome",
                        "body",
                        "Hello",
                        "crowns",
                        0,
                        "energy",
                        0,
                        "items",
                        "[]");
                check(welcome.enabled() && welcome.subject().equals("Welcome"), "WebUI welcome mail save");
                var refreshedMail = (Map<?, ?>) service.read("mail", new AdminService.Input(Map.of()));
                check(
                        ((MailCampaignStore.Welcome) refreshedMail.get("welcome")).enabled(),
                        "WebUI mail read includes the welcome letter");
                Path news = root.resolve("content/shared/news");
                Files.createDirectories(news);
                Files.writeString(news.resolve("news.yml"), "enabled: false\npacks: []\n");
                String digest = ContentFiles.digest(news.resolve("news.yml"));
                write(service, "news-save", "revision", digest, "yaml", "enabled: false\npacks: []\n# reviewed\n");
                String changed = Files.readString(news.resolve("news.yml"));
                refused(() -> write(service, "news-save", "revision", digest, "yaml", "enabled: true\npacks: []\n"));
                check(Files.readString(news.resolve("news.yml")).equals(changed), "stale News update preserved");
                refused(() -> write(
                        service,
                        "news-save",
                        "revision",
                        ContentFiles.digest(news.resolve("news.yml")),
                        "yaml",
                        "enabled: true\npacks: []\n"));
                check(Files.readString(news.resolve("news.yml")).equals(changed), "invalid News update rolled back");
                var image = new java.awt.image.BufferedImage(570, 300, java.awt.image.BufferedImage.TYPE_INT_ARGB);
                var encoded = new ByteArrayOutputStream();
                javax.imageio.ImageIO.write(image, "png", encoded);
                String imageData = Base64.getEncoder().encodeToString(encoded.toByteArray());
                var uploaded = (Map<?, ?>) write(service, "news-upload", "name", "featured.png", "data", imageData);
                String imageName = (String) uploaded.get("image");
                check(Files.exists(news.resolve(imageName)), "safe image upload stays in News root");
                check(
                        write(service, "news-upload", "name", "featured.png", "data", imageData)
                                .equals(uploaded),
                        "uploads are hash deduplicated");
                refused(() -> write(service, "news-upload", "name", "../escape.png", "data", imageData));
                refused(() -> write(service, "news-upload", "name", "image.jpg", "data", imageData));
                String visual = Json.stringify(Map.of(
                        "enabled",
                        true,
                        "packs",
                        List.of(Map.of(
                                "featured",
                                Map.of(
                                        "image",
                                        imageName,
                                        "tooltip",
                                        "Featured & useful",
                                        "action",
                                        "depot",
                                        "argument",
                                        "",
                                        "url",
                                        "")))));
                write(
                        service,
                        "news-visual-save",
                        "revision",
                        ContentFiles.digest(news.resolve("news.yml")),
                        "catalog",
                        visual);
                var published = NewsYaml.load(news);
                check(
                        published.enabled()
                                && published
                                        .packs()
                                        .getFirst()
                                        .featured()
                                        .tooltip()
                                        .equals("Featured & useful")
                                && published.propertyList(0).contains("depot"),
                        "visual editor preserves native News schema and action");
                Path config = root.resolve("config/server.yml");
                var initialWelcome = (Map<?, ?>) service.read("welcome", new AdminService.Input(Map.of()));
                check(
                        initialWelcome.get("message").equals(ServerSettings.DEFAULT_WELCOME_MESSAGE)
                                && initialWelcome.get("icon").equals(ServerSettings.DEFAULT_LOGIN_FOCUS_ICON)
                                && initialWelcome.get("revision").equals("absent")
                                && !Files.exists(config),
                        "welcome defaults come from the bundled configuration without creating files");
                var savedWelcome = (Map<?, ?>) write(
                        service,
                        "welcome-save",
                        "message",
                        "Welcome, hero!",
                        "icon",
                        "ui/minimap/objective.png",
                        "revision",
                        initialWelcome.get("revision"));
                String configured = Files.readString(config);
                check(
                        savedWelcome.get("message").equals("Welcome, hero!")
                                && savedWelcome.get("icon").equals("ui/minimap/objective.png")
                                && configured.contains("welcome-message: 'Welcome, hero!'")
                                && configured.contains("login-focus-icon: 'ui/minimap/objective.png'")
                                && configured.contains("# Folder name under content/maps"),
                        "welcome save preserves comments and marks both settings");
                refused(() ->
                        write(service, "welcome-save", "message", "Other", "revision", initialWelcome.get("revision")));
                check(Files.readString(config).equals(configured), "stale welcome update preserved");
                refused(() -> write(
                        service, "welcome-save", "message", "x".repeat(257), "revision", savedWelcome.get("revision")));
                check(Files.readString(config).equals(configured), "invalid welcome update rolled back");
                refused(() -> write(
                        service,
                        "welcome-save",
                        "message",
                        "Welcome, hero!",
                        "icon",
                        "ui/not-a-stock-icon.png",
                        "revision",
                        savedWelcome.get("revision")));
                check(
                        Files.readString(config).contains("login-focus-icon: 'ui/minimap/objective.png'"),
                        "unknown artwork rolled back");
                Files.writeString(config, configured.replace("Welcome, hero!", "Edited by hand"));
                check(
                        ((Map<?, ?>) service.read("welcome", new AdminService.Input(Map.of())))
                                .get("message")
                                .equals("Edited by hand"),
                        "external configuration edits are read");
                check(
                        ((Map<?, ?>) write(
                                        service,
                                        "welcome-save",
                                        "message",
                                        "",
                                        "revision",
                                        ContentFiles.digest(config)))
                                .get("message")
                                .equals(""),
                        "empty welcome disables the notice from the WebUI");
                var sprites = accounts.worldProfile("Alice", "Alice-Knight");
                accounts.progress(
                        "Alice", "Alice-Knight", 3, 2, 1200, account, sprites.worldId(), "Drakon", sprites.revision());
                view = (AdminViews.KnightView) service.read(
                        "knight-view", new AdminService.Input(Map.of("username", "Alice", "knight", "Alice-Knight")));
                check(
                        view.sprites().size() == 1
                                && view.sprites().getFirst().displayedLevel()
                                        == view.sprites().getFirst().state().level() + 1
                                && Boolean.FALSE.equals(
                                        view.sprites().getFirst().active())
                                && view.sprites().getFirst().live() == null
                                && view.sprites().getFirst().hungry()
                                && view.sprites().getFirst().appetitePoints() == 5
                                && view.sprites().getFirst().appetiteReturnsAt() <= System.currentTimeMillis()
                                && view.sprites().getFirst().perkIcon().isEmpty(),
                        "Sprite inspection exposes exact progression, appetite and offline deployment state");
                check(
                        view.sprites().getFirst().state().harness() == 0
                                && view.sprites().getFirst().harness().config().equals("Iron Harness"),
                        "implicit base harness matches native serialization and simulation");
                check(
                        view.spriteDefinitions().contains("Drakon")
                                && view.spritePointLevels().contains(85)
                                && view.spriteUltimateLevels().equals(List.of(89, 94, 99))
                                && view.sprites().getFirst().perkUnlocked().size()
                                        == content.town().perks().size()
                                && view.sprites().getFirst().harnesses().stream()
                                        .anyMatch(h -> h.config().equals("Crystal Harness")
                                                && h.damageType().equals("ELEMENTAL")
                                                && h.compatible())
                                && view.sprites().getFirst().harnesses().stream()
                                        .anyMatch(h -> h.config().equals("Golden Harness") && !h.compatible()),
                        "the editor receives the catalogue's point table, ultimate gates and harness compatibility");

                // The stock GM setters accept a state the client cannot show: an ultimate
                // before its level, an over-budget rank sheet, a harness the sprite's damage
                // type forbids, or a sprite id owned by someone else. The console route
                // checks each rule and rolls the transaction back with the old sprite intact.
                var spriteProfile = accounts.worldProfile("Alice", "Alice-Knight");
                var drakon = spriteProfile.town().sprites().getFirst();
                int drakonId = drakon.id(), spriteWorld = spriteProfile.worldId();
                int spriteAccount = spriteProfile.accountId();
                long spriteRevision = spriteProfile.revision();
                refused(() -> write(
                        service,
                        "sprite",
                        "username",
                        "Alice",
                        "knight",
                        "Alice-Knight",
                        "spriteId",
                        drakonId,
                        "level",
                        98,
                        "powers",
                        "3,3,3,3,3,3,3,3,3",
                        "ultimates",
                        "1,2,1",
                        "perk",
                        "",
                        "harness",
                        "",
                        "accountId",
                        spriteAccount,
                        "worldId",
                        spriteWorld,
                        "revision",
                        spriteRevision));
                check(
                        accounts.worldProfile("Alice", "Alice-Knight")
                                        .town()
                                        .sprites()
                                        .getFirst()
                                        .level()
                                == drakon.level(),
                        "an ultimate before its level is refused and the sprite keeps its old level");
                refused(() -> write(
                        service,
                        "sprite",
                        "username",
                        "Alice",
                        "knight",
                        "Alice-Knight",
                        "spriteId",
                        drakonId,
                        "level",
                        10,
                        "powers",
                        "3,3,3,3,3,3,3,3,3",
                        "ultimates",
                        "0,0,0",
                        "perk",
                        "",
                        "harness",
                        "",
                        "accountId",
                        spriteAccount,
                        "worldId",
                        spriteWorld,
                        "revision",
                        accounts.worldProfile("Alice", "Alice-Knight").revision()));
                check(
                        accounts.worldProfile("Alice", "Alice-Knight")
                                .town()
                                .sprites()
                                .getFirst()
                                .powers()
                                .equals(drakon.powers()),
                        "an over-budget rank sheet is refused and the old ranks survive");
                refused(() -> write(
                        service,
                        "sprite",
                        "username",
                        "Alice",
                        "knight",
                        "Alice-Knight",
                        "spriteId",
                        drakonId,
                        "level",
                        99,
                        "powers",
                        "0,0,0,0,0,0,0,0,0",
                        "ultimates",
                        "0,0,0",
                        "perk",
                        "",
                        "harness",
                        "Golden Harness",
                        "accountId",
                        spriteAccount,
                        "worldId",
                        spriteWorld,
                        "revision",
                        accounts.worldProfile("Alice", "Alice-Knight").revision()));
                check(
                        accounts.worldProfile("Alice", "Alice-Knight")
                                        .town()
                                        .sprites()
                                        .getFirst()
                                        .harness()
                                == 0,
                        "a harness whose damage type the sprite restricts is refused");
                refused(() -> write(
                        service,
                        "sprite",
                        "username",
                        "Alice",
                        "knight",
                        "Alice-Knight",
                        "spriteId",
                        999_999,
                        "level",
                        1,
                        "powers",
                        "0,0,0,0,0,0,0,0,0",
                        "ultimates",
                        "0,0,0",
                        "perk",
                        "",
                        "harness",
                        "",
                        "accountId",
                        spriteAccount,
                        "worldId",
                        spriteWorld,
                        "revision",
                        accounts.worldProfile("Alice", "Alice-Knight").revision()));
                check(
                        accounts.worldProfile("Alice", "Alice-Knight")
                                        .town()
                                        .sprites()
                                        .size()
                                == 1,
                        "editing an unowned sprite id is refused");

                write(
                        service,
                        "sprite",
                        "username",
                        "Alice",
                        "knight",
                        "Alice-Knight",
                        "spriteId",
                        drakonId,
                        "level",
                        99,
                        "powers",
                        "3,3,3,3,3,3,3,3,3",
                        "ultimates",
                        "1,2,1",
                        "perk",
                        0,
                        "harness",
                        "Crystal Harness",
                        "accountId",
                        spriteAccount,
                        "worldId",
                        spriteWorld,
                        "revision",
                        accounts.worldProfile("Alice", "Alice-Knight").revision());
                var editedSprite =
                        accounts.worldProfile("Alice", "Alice-Knight").town();
                check(
                        editedSprite.sprites().getFirst().level() == 99
                                && editedSprite.sprites().getFirst().powers().equals(List.of(3, 3, 3, 3, 3, 3, 3, 3, 3))
                                && editedSprite.sprites().getFirst().ultimates().equals(List.of(1, 2, 1))
                                && editedSprite.sprites().getFirst().perk() == 0
                                && editedSprite.sprites().getFirst().perks().contains(0)
                                && editedSprite.harnesses().stream()
                                        .anyMatch(h -> h.config().equals("Crystal Harness")),
                        "a legal edit stores level, ranks, ultimates, the granted trait and the harness row");

                refused(() -> write(
                        service,
                        "sprite-create",
                        "username",
                        "Alice",
                        "knight",
                        "Alice-Knight",
                        "config",
                        "Drakon",
                        "accountId",
                        spriteAccount,
                        "worldId",
                        spriteWorld,
                        "revision",
                        accounts.worldProfile("Alice", "Alice-Knight").revision()));
                refused(() -> write(
                        service,
                        "sprite-create",
                        "username",
                        "Alice",
                        "knight",
                        "Alice-Knight",
                        "config",
                        "No Such Sprite",
                        "accountId",
                        spriteAccount,
                        "worldId",
                        spriteWorld,
                        "revision",
                        accounts.worldProfile("Alice", "Alice-Knight").revision()));
                write(
                        service,
                        "sprite-create",
                        "username",
                        "Alice",
                        "knight",
                        "Alice-Knight",
                        "config",
                        "Maskeraith",
                        "accountId",
                        spriteAccount,
                        "worldId",
                        spriteWorld,
                        "revision",
                        accounts.worldProfile("Alice", "Alice-Knight").revision());
                var roster = accounts.worldProfile("Alice", "Alice-Knight");
                var maskeraith = roster.town().sprites().stream()
                        .filter(s -> s.config().equals("Maskeraith"))
                        .findFirst()
                        .orElseThrow();
                check(
                        roster.town().sprites().size() == 2 && roster.town().equippedSprite() == drakonId,
                        "adding a sprite keeps the current sprite equipped");
                write(
                        service,
                        "sprite-equip",
                        "username",
                        "Alice",
                        "knight",
                        "Alice-Knight",
                        "spriteId",
                        maskeraith.id(),
                        "accountId",
                        spriteAccount,
                        "worldId",
                        spriteWorld,
                        "revision",
                        roster.revision());
                check(
                        accounts.worldProfile("Alice", "Alice-Knight").town().equippedSprite() == maskeraith.id(),
                        "the console equips an owned sprite");
                refused(() -> write(
                        service,
                        "sprite-equip",
                        "username",
                        "Alice",
                        "knight",
                        "Alice-Knight",
                        "spriteId",
                        999_999,
                        "accountId",
                        spriteAccount,
                        "worldId",
                        spriteWorld,
                        "revision",
                        accounts.worldProfile("Alice", "Alice-Knight").revision()));
                check(
                        accounts.worldProfile("Alice", "Alice-Knight").town().equippedSprite() == maskeraith.id(),
                        "equipping an unowned sprite is refused and the old sprite stays");
            }
            System.out.println(
                    "PASS: WebUI domain actions, ownership, revision guards, inventory/accessory rollback, Depot, auctions and atomic News validation");
        } finally {
            try (var walk = Files.walk(root)) {
                for (var p : walk.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
            }
        }
    }

    private static Object write(AdminService service, String route, Object... pairs) throws IOException {
        var p = new HashMap<String, String>();
        for (int i = 0; i < pairs.length; i += 2) p.put(pairs[i].toString(), pairs[i + 1].toString());
        return service.write(route, input(route, p));
    }

    private static AdminService.Input input(String route, Map<String, String> p) {
        var copy = new HashMap<>(p);
        copy.put("confirmation", route);
        return new AdminService.Input(copy);
    }

    private interface Action {
        void run() throws Exception;
    }

    private static void refused(Action a) throws Exception {
        try {
            a.run();
            throw new AssertionError("Unsafe action accepted");
        } catch (IOException expected) {
        }
    }
}
