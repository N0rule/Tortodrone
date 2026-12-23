package org.tortodrone.web;

import static org.tortodrone.support.TestWire.check;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.tortodrone.account.AccountStore;
import org.tortodrone.account.Passwords;
import org.tortodrone.character.CharacterStore;
import org.tortodrone.core.Json;
import org.tortodrone.core.character.Currency;
import org.tortodrone.core.character.ItemCatalog;
import org.tortodrone.core.config.WebSettings;
import org.tortodrone.server.*;

/** Real single-listener HTTP requests, disposable identities and game data only. */
public final class WebUiTest {
    private static final String PASSWORD = "disposable-web-password";
    private static String secret, cookie, csrf, adminPrefix;
    private static int port;

    public static void main(String[] args) throws Exception {
        org.tortodrone.support.PostgresFixture.ensure();
        Path root = Files.createTempDirectory("tortodrone-webui-");
        try {
            Path data = root.resolve("data"),
                    news = root.resolve("content/shared/news"),
                    frontend = root.resolve("webui"),
                    adminFrontend = frontend.resolve("admin/app");
            Files.createDirectories(data);
            Files.createDirectories(news);
            Files.createDirectories(frontend.resolve("assets"));
            Files.createDirectories(adminFrontend.resolve("assets/js/pages"));
            Files.write(news.resolve("public.png"), new byte[] {1, 2, 3});
            Files.writeString(frontend.resolve("index.html"), "<html>Player Portal</html>");
            Files.writeString(frontend.resolve("assets/public.css"), "body { color: navy; }");
            Files.writeString(adminFrontend.resolve("index.html"), "<html>Administration</html>");
            Files.writeString(adminFrontend.resolve("assets/js/pages/fixture.js"), "export const fixture = true;");
            Files.writeString(adminFrontend.resolve("assets/fixture.css"), "body { color: blue; }");
            Files.writeString(adminFrontend.resolve("assets/manifest.json"), "{}");
            Files.write(adminFrontend.resolve("assets/fixture.webp"), new byte[] {1, 2, 3});
            WebIdentityStore.createProxyKey(data.resolve("webui-proxy.key"));
            secret = Files.readString(data.resolve("webui-proxy.key")).strip();
            if (Files.getFileStore(data).supportsFileAttributeView("posix"))
                check(
                        Files.getPosixFilePermissions(data.resolve("webui-proxy.key"))
                                .equals(java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")),
                        "proxy secret private from creation");
            try {
                WebIdentityStore.createProxyKey(data.resolve("webui-proxy.key"));
                throw new AssertionError("Existing proxy key overwritten");
            } catch (FileAlreadyExistsException expected) {
            }
            check(
                    secret.equals(
                            Files.readString(data.resolve("webui-proxy.key")).strip()),
                    "existing secret preserved");
            // A real keypair so the identity route is exercised end to end: the
            // public file is what the client reads, and the fingerprint must be the
            // SHA-256 of the same SubjectPublicKeyInfo bytes openssl would print.
            Path settingsPath = org.tortodrone.core.config.ServerSettings.defaultPath(root);
            var generator = java.security.KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            var pair = generator.generateKeyPair();
            var publicKey = (java.security.interfaces.RSAPublicKey) pair.getPublic();
            Files.createDirectories(data.resolve("keys"));
            Files.writeString(
                    data.resolve("keys/public.txt"),
                    publicKey.getModulus().toString(16) + "#"
                            + publicKey.getPublicExponent().toString(16));
            String expectedFingerprint = fingerprint(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(pair.getPublic().getEncoded()));
            String goodPublicKey = publicKey.getModulus().toString(16) + "#"
                    + publicKey.getPublicExponent().toString(16);
            firstRunSetup(root, news, frontend);
            var database = new org.tortodrone.storage.Database(data, false);
            var identities = new WebIdentityStore(database);
            identities.put("administrator", PASSWORD.toCharArray(), WebIdentityStore.Role.ADMINISTRATOR);
            identities.put("viewer", PASSWORD.toCharArray(), WebIdentityStore.Role.VIEWER);
            identities.put("moderator", PASSWORD.toCharArray(), WebIdentityStore.Role.MODERATOR);
            check(
                    identities.authenticate("administrator", "incorrect-password".toCharArray()) == null,
                    "wrong password rejected");
            var settings = new WebSettings(true, "https://admin.example", "reverse-proxy");
            var clock = new AtomicLong(System.currentTimeMillis());
            var security = new WebSecurity(settings, identities, data, clock::get);
            adminPrefix = security.adminPrefix();
            var control = new ServerControl("test", data);
            try (var accounts = new AccountStore(data, false, ItemCatalog.starter());
                    var log = new ServerLog(data.resolve("logs"));
                    var service = new AdminService(accounts, control, log, root, null, settingsPath, data)) {
                var handler = new AdminHandler(security, identities, service, frontend);
                try (var http = NewsServer.start(InetAddress.getLoopbackAddress(), 0, news, x -> {}, handler)) {
                    port = http.port();
                    check(
                            request("GET", "/news/public.png", null, Map.of()).status == 200,
                            "News public on shared listener");
                    check(request("GET", adminPrefix, null, Map.of()).status == 403, "direct HTTP refused");
                    var portalRoot = request("GET", "/", null, headers());
                    check(
                            portalRoot.status == 200 && portalRoot.body.contains("Player Portal"),
                            "root serves public player portal");
                    check(
                            request("GET", "/assets/public.css", null, headers()).status == 200
                                    && request("GET", "/assets/js/pages/fixture.js", null, headers()).status == 404,
                            "public assets served at /assets/ without exposing admin-only JS");
                    var bareAdmin = request("GET", "/admin", null, headers());
                    var slashAdmin = request("GET", "/admin/", null, headers());
                    var wrongAdmin = request("GET", "/admin/wrong-secret-value/", null, headers());
                    check(
                            bareAdmin.status == 404
                                    && slashAdmin.status == 404
                                    && wrongAdmin.status == 404
                                    && bareAdmin.body.equals(slashAdmin.body)
                                    && slashAdmin.body.equals(wrongAdmin.body)
                                    && !bareAdmin.headers.containsKey("location")
                                    && !slashAdmin.headers.containsKey("location")
                                    && !wrongAdmin.headers.containsKey("location"),
                            "/admin, /admin/ and wrong secrets all return the exact same plain 404 without redirect");
                    check(request("GET", adminPrefix, null, headers()).status == 200, "trusted frontend");
                    var module = request("GET", adminPrefix + "assets/js/pages/fixture.js", null, headers());
                    check(
                            module.status == 200
                                    && module.headers.get("content-type").startsWith("text/javascript"),
                            "nested modules have JavaScript MIME");
                    var conditional = headers();
                    conditional.put("If-None-Match", module.headers.get("etag"));
                    check(
                            request("GET", adminPrefix + "assets/js/pages/fixture.js", null, conditional).status == 304,
                            "static assets revalidate by content hash");
                    String replacement = "export const fixture = false;";
                    Path moduleFile = adminFrontend.resolve("assets/js/pages/fixture.js");
                    var modified = Files.getLastModifiedTime(moduleFile);
                    Files.writeString(moduleFile, replacement);
                    Files.setLastModifiedTime(moduleFile, modified);
                    var changed = request("GET", adminPrefix + "assets/js/pages/fixture.js", null, conditional);
                    String expectedTag = "\""
                            + HexFormat.of()
                                    .formatHex(java.security.MessageDigest.getInstance("SHA-256")
                                            .digest(replacement.getBytes(StandardCharsets.UTF_8)))
                            + "\"";
                    check(
                            changed.status == 200
                                    && changed.body.equals(replacement)
                                    && changed.headers.get("etag").equals(expectedTag),
                            "response hash follows exact served bytes even with unchanged modification time");
                    check(
                            request("GET", adminPrefix + "assets/missing.js", null, headers()).status == 404,
                            "missing static asset returns not found");
                    Files.write(adminFrontend.resolve("assets/empty.css"), new byte[0]);
                    var empty = request("GET", adminPrefix + "assets/empty.css", null, headers());
                    check(
                            empty.status == 200 && empty.body.isEmpty(),
                            "empty assets finish without a chunked response body");
                    Files.write(adminFrontend.resolve("assets/large.json"), new byte[2 * 1024 * 1024 + 1]);
                    check(
                            request("GET", adminPrefix + "assets/large.json", null, headers()).status == 409,
                            "oversized assets are refused");
                    check(
                            request("GET", adminPrefix + "assets/fixture.webp", null, headers())
                                    .headers
                                    .get("content-type")
                                    .equals("image/webp"),
                            "optimized image MIME");
                    check(
                            request("GET", adminPrefix + "assets/manifest.json", null, headers()).status == 200,
                            "icon manifest served");
                    if (Files.getFileStore(frontend).supportsFileAttributeView("posix")) {
                        Files.writeString(root.resolve("private.json"), "private fixture");
                        Files.createSymbolicLink(
                                adminFrontend.resolve("assets/escape.json"), root.resolve("private.json"));
                        check(
                                request("GET", adminPrefix + "assets/escape.json", null, headers()).status != 200,
                                "static assets cannot escape by symlink");
                    }
                    var bad = headers();
                    bad.put("X-Tortodrone-Proxy", "wrong");
                    check(request("GET", adminPrefix, null, bad).status == 403, "forged proxy rejected");
                    bad = headers();
                    bad.put("X-Forwarded-For", "127.0.0.1");
                    check(request("GET", adminPrefix, null, bad).status == 403, "untrusted forwarded chain rejected");
                    bad = headers();
                    bad.put("Host", "evil.example");
                    check(request("GET", adminPrefix, null, bad).status == 403, "host rejected");
                    check(get("status").status == 401, "API requires authentication");
                    bad = headers();
                    bad.put("Origin", "https://evil.example");
                    check(
                            request(
                                                    "POST",
                                                    adminPrefix + "api/login",
                                                    form(Map.of("username", "administrator", "password", PASSWORD)),
                                                    bad)
                                            .status
                                    == 403,
                            "cross-origin login rejected");
                    login("administrator");
                    check(get("session").status == 200, "server-side session");
                    check(get("status").status == 200, "dashboard DTO serialization");
                    check(
                            get("console").status == 200
                                    && post("console", Map.of("command", "help", "confirmation", "console"))
                                            .body
                                            .contains("kick <session-id>"),
                            "administrator console help uses the allowed vocabulary");
                    check(
                            post("console", Map.of("command", "status", "confirmation", "console")).status == 200,
                            "console reads typed server status");
                    check(
                            post("console", Map.of("command", "stop", "confirmation", "console")).status == 400,
                            "console actions require explicit command confirmation");
                    check(
                            post(
                                                    "console",
                                                    Map.of(
                                                            "command",
                                                            "shutdown",
                                                            "commandConfirmation",
                                                            "shutdown",
                                                            "confirmation",
                                                            "console"))
                                            .status
                                    == 400,
                            "console full shutdown requires its own phrase");
                    for (String command : List.of(
                            "help; stop", "status\nstop", "account password operator secret", "../secret", "kick -1")) {
                        var refused = post(
                                "console",
                                Map.of("command", command, "commandConfirmation", command, "confirmation", "console"));
                        check(refused.status == 400, "console refuses unsupported syntax and unsafe arguments");
                        // A prompt must answer with the prompt's own words, not the
                        // generic field-validation sentence.
                        check(
                                refused.body.contains("Unsupported command; use help")
                                        || refused.body.contains("Invalid command")
                                        || refused.body.contains("Invalid session"),
                                "console refusals name the reason at the prompt");
                    }
                    var create = Map.of(
                            "username",
                            "Alice",
                            "password",
                            "game-password",
                            "gm",
                            "true",
                            "confirmation",
                            "account-create");
                    bad = headers();
                    bad.put("Cookie", cookie);
                    check(
                            request("POST", adminPrefix + "api/account-create", form(create), bad).status == 403,
                            "CSRF required");
                    check(post("account-create", create).status == 200, "authorized account creation");
                    int account = accounts.list().getFirst().id();
                    check(
                            post(
                                                    "account-gm",
                                                    Map.of(
                                                            "username",
                                                            "Alice",
                                                            "accountId",
                                                            account + 1,
                                                            "gm",
                                                            false,
                                                            "confirmation",
                                                            "account-gm"))
                                            .status
                                    == 409,
                            "stale account identity rejected");
                    check(accounts.list().getFirst().gameMaster(), "failed modification rolled back");
                    check(
                            post(
                                                    "account-delete",
                                                    Map.of(
                                                            "username",
                                                            "Alice",
                                                            "accountId",
                                                            account,
                                                            "confirmation",
                                                            "account-delete",
                                                            "nameConfirmation",
                                                            "wrong"))
                                            .status
                                    == 400,
                            "destructive name confirmation required");
                    check(get("../assets/app.js").status == 404, "traversal rejected");
                    check(
                            request("GET", adminPrefix + "%2e%2e/data/webui.sqlite", null, authenticated()).status
                                    == 404,
                            "encoded traversal rejected");
                    check(
                            request("GET", adminPrefix + "assets/secret.key", null, authenticated()).status == 404,
                            "static allowlist");
                    var welcome = (Map<?, ?>) Json.parse(get("welcome").body);
                    check(
                            welcome.get("message")
                                    .equals(org.tortodrone.core.config.ServerSettings.DEFAULT_WELCOME_MESSAGE),
                            "welcome setting is readable");
                    check(
                            post(
                                                            "welcome-save",
                                                            Map.of(
                                                                    "message",
                                                                    "Welcome, knight!",
                                                                    "revision",
                                                                    welcome.get("revision"),
                                                                    "confirmation",
                                                                    "welcome-save"))
                                                    .status
                                            == 200
                                    && Files.readString(root.resolve("config/server.yml"))
                                            .contains("welcome-message: 'Welcome, knight!'"),
                            "welcome setting writes server.yml");
                    var latestWelcome = (Map<?, ?>) Json.parse(get("welcome").body);
                    var invalidWelcome = post(
                            "welcome-save",
                            Map.of(
                                    "message",
                                    "x".repeat(257),
                                    "revision",
                                    latestWelcome.get("revision"),
                                    "confirmation",
                                    "welcome-save"));
                    check(
                            invalidWelcome.status == 422 && invalidWelcome.body.contains("at most 256 characters"),
                            "welcome bounds reach the browser without filesystem detail");
                    check(
                            post("account-create", Map.of("padding", "x".repeat(66000))).status == 400,
                            "request size bounded");
                    // Read while the administrator session is still live; the signed-out
                    // case is covered by the logout check below.
                    var identity = get("identity");
                    check(
                            identity.status == 200
                                    && identity.body.contains("\"fingerprint\":\"" + expectedFingerprint + "\"")
                                    && identity.body.contains("\"publicKey\":\"")
                                    && identity.body.contains("\"bits\":2048")
                                    && !identity.body.contains("private")
                                    && !identity.body.contains("PRIVATE"),
                            "administrator reads the public server identity without private material");
                    // The identity route must stay truthful when the key file is
                    // broken, missing, or replaced, and HEAD must match GET.
                    var head = request("HEAD", adminPrefix + "api/identity", null, authenticated());
                    check(
                            head.status == 200
                                    && "no-store".equals(head.headers.get("cache-control"))
                                    && !head.body.contains("fingerprint"),
                            "HEAD answers like GET without a body and is never cached");
                    Files.writeString(data.resolve("keys/public.txt"), "not-hex#zz");
                    check(
                            get("identity").body.contains("\"available\":false"),
                            "a malformed key file is reported as unavailable, not as an error");
                    Files.writeString(data.resolve("keys/public.txt"), "0f#03");
                    check(
                            get("identity").body.contains("\"available\":false"),
                            "a modulus that cannot be a handshake key is reported as unavailable");
                    Files.delete(data.resolve("keys/public.txt"));
                    check(
                            get("identity").body.contains("\"available\":false"),
                            "a missing key file is reported as unavailable");
                    Files.writeString(data.resolve("keys/public.txt"), goodPublicKey);
                    check(
                            get("identity").body.contains("\"available\":true"),
                            "a restored key file makes the identity available again");
                    check(
                            post("logout", Map.of()).status == 200
                                    && get("status").status == 401
                                    && get("identity").status == 401,
                            "logout revokes session");
                    login("viewer");
                    check(get("identity").status == 200, "a viewer can read the public server identity");
                    check(
                            get("console").status == 403
                                    && post("console", Map.of("command", "status", "confirmation", "console")).status
                                            == 403,
                            "viewer cannot access console");
                    check(get("status").status == 200 && get("accounts").status == 403, "viewer monitoring only");
                    check(post("stop", Map.of("confirmation", "stop")).status == 403, "viewer cannot stop listener");
                    check(
                            get("metrics").status == 200
                                    && get("catalogue").status == 403
                                    && get("knights-all").status == 403
                                    && get("guilds").status == 403,
                            "new reads preserve role boundaries");
                    check(
                            post(
                                                    "news-upload",
                                                    Map.of(
                                                            "name",
                                                            "fixture.png",
                                                            "data",
                                                            "AA==",
                                                            "confirmation",
                                                            "news-upload"))
                                            .status
                                    == 403,
                            "image uploads require administrator permission");
                    login("moderator");
                    check(
                            get("console").status == 403
                                    && post("console", Map.of("command", "help", "confirmation", "console")).status
                                            == 403,
                            "moderator cannot access console");
                    check(get("accounts").status == 200 && get("depot").status == 403, "moderator scope");
                    check(post("account-create", create).status == 403, "moderator cannot create account");
                    check(
                            get("catalogue").status == 200
                                    && get("knights-all").status == 200
                                    && get("guilds").status == 200,
                            "moderator read-only inspection");
                    clock.addAndGet(31 * 60_000);
                    check(get("status").status == 401, "idle session expires");
                    login("administrator");
                    identities.put("administrator", PASSWORD.toCharArray(), WebIdentityStore.Role.ADMINISTRATOR);
                    check(get("status").status == 401, "credential reset revokes sessions");
                    login("administrator");
                    identities.revoke("administrator");
                    identities.put("administrator", PASSWORD.toCharArray(), WebIdentityStore.Role.ADMINISTRATOR);
                    check(get("status").status == 401, "delete and recreate cannot resurrect old sessions");
                    login("administrator");
                    for (int i = 0; i < 16; i++) {
                        clock.addAndGet(29 * 60_000);
                        check(get("status").status == 200, "active session before absolute expiry");
                    }
                    clock.addAndGet(17 * 60_000);
                    check(get("status").status == 401, "absolute eight-hour expiry despite activity");
                    check(!identities.audit().isEmpty(), "persistent action audit");
                    for (int i = 0; i < 12; i++) security.allowLogin("203.0.113.9");
                    check(!security.allowLogin("203.0.113.9"), "bounded per-address login rate");
                    check(security.allowLogin("203.0.113.10"), "one noisy address cannot lock out another");
                    clock.addAndGet(61_000);
                    check(security.allowLogin("203.0.113.9"), "the login window resets after a minute");
                    playerPortal(data, accounts, security, clock);
                }
                httpMode(root, news, frontend, identities, service);
                automaticHttpMode(root, news, frontend, identities, service);
                cookie = null;
                csrf = null;
                try (var http = NewsServer.start(
                        InetAddress.getLoopbackAddress(),
                        org.tortodrone.core.config.ServerSettings.DEFAULT_NEWS_PORT,
                        news,
                        x -> {})) {
                    port = http.port();
                    check(
                            port == 8080 && request("GET", "/news/public.png", null, Map.of()).status == 200,
                            "public News on default port 8080");
                } catch (java.net.BindException occupied) {
                    System.out.println(
                            "SKIP: port 8080 already occupied; default configuration and ephemeral listener verified");
                }
                try (var http = NewsServer.start(InetAddress.getLoopbackAddress(), 0, news, x -> {})) {
                    port = http.port();
                    check(request("GET", "/news/public.png", null, Map.of()).status == 200, "News with WebUI disabled");
                    check(request("GET", "/admin/", null, headers()).status == 404, "disabled admin routes absent");
                }
            }
            try {
                new WebSettings(true, "http://remote.example", "reverse-proxy");
                throw new AssertionError("plaintext origin accepted");
            } catch (IllegalArgumentException expected) {
            }
            try (var c = org.tortodrone.support.PostgresFixture.connection(data);
                    var s = c.createStatement()) {
                s.execute("UPDATE schema_migrations SET version=999");
            }
            try {
                new org.tortodrone.storage.Database(data, false);
                throw new AssertionError("unknown schema accepted");
            } catch (IOException expected) {
                check(expected.getMessage().contains("Unsupported PostgreSQL schema"), "unknown schema is refused");
            }
            System.out.println(
                    "PASS: shared News, opt-in direct HTTP and default HTTPS proxy, Host/Origin/CSRF, roles, cookies, revocation, expiration, audit and rollback");
        } finally {
            try (var walk = Files.walk(root)) {
                for (var p : walk.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
            }
        }
    }

    /** Byte-pair, colon-separated SHA-256 digest, the form every tool prints. */
    private static String fingerprint(byte[] digest) {
        var text = new StringBuilder();
        for (byte value : digest) {
            if (!text.isEmpty()) text.append(':');
            text.append(Character.toUpperCase(Character.forDigit((value >> 4) & 0xf, 16)));
            text.append(Character.toUpperCase(Character.forDigit(value & 0xf, 16)));
        }
        return text.toString();
    }

    private static void firstRunSetup(Path root, Path news, Path frontend) throws Exception {
        Path data = root.resolve("setup-data");
        var database = new org.tortodrone.storage.Database(data, false);
        var identities = new WebIdentityStore(database);
        var settings = new WebSettings(true, "http://0.0.0.0", "http");
        var old = new WebSecurity(settings, identities, data);
        String expiredCode = old.setupCode();
        var security = new WebSecurity(settings, identities, data);
        String code = security.setupCode();
        check(code != null && code.matches("[0-9]{8}"), "short cryptographically random numeric setup code");
        var locked = new WebSecurity(settings, identities, data);
        for (int attempt = 0; attempt < 10; attempt++)
            check(
                    locked.setup("invalid", "LockedAdmin", PASSWORD.toCharArray()) == null,
                    "wrong setup attempt rejected");
        check(
                locked.setup(locked.setupCode(), "LockedAdmin", PASSWORD.toCharArray()) == null
                        && identities.list().isEmpty(),
                "ten incorrect guesses lock setup until process restart without creating an account");
        check(code != null && !code.equals(expiredCode), "setup capability changes on process restart");
        try (var accounts = new AccountStore(data, false, ItemCatalog.starter());
                var log = new ServerLog(data.resolve("logs"));
                var service = new AdminService(accounts, new ServerControl("setup", data), log, root);
                var http = NewsServer.start(
                        InetAddress.getLoopbackAddress(),
                        0,
                        news,
                        x -> {},
                        new AdminHandler(security, identities, service, frontend))) {
            port = http.port();
            String prefix = security.adminPrefix();
            var h = new HashMap<String, String>();
            h.put("Host", "127.0.0.1:" + port);
            h.put("Origin", "http://127.0.0.1:" + port);
            var state = request("GET", prefix + "api/setup", null, h);
            check(
                    state.status == 200 && state.body.contains("true") && !state.body.contains(code),
                    "first-run state is public but never reveals the code");
            var fields = new HashMap<String, Object>(Map.of(
                    "username",
                    "FirstAdmin",
                    "password",
                    PASSWORD,
                    "passwordConfirmation",
                    PASSWORD,
                    "setupCode",
                    expiredCode));
            check(
                    request("POST", prefix + "api/setup", form(fields), h).status == 403,
                    "old setup capability rejected");
            fields.put("setupCode", code);
            var cross = new HashMap<>(h);
            cross.put("Origin", "http://evil.example");
            check(
                    request("POST", prefix + "api/setup", form(fields), cross).status == 403,
                    "setup requires same Origin");
            fields.put("passwordConfirmation", "mismatch");
            check(request("POST", prefix + "api/setup", form(fields), h).status == 400, "setup password confirmation");
            fields.put("passwordConfirmation", PASSWORD);
            var created = request("POST", prefix + "api/setup", form(fields), h);
            check(created.status == 200, "browser creates first administrator");
            check(
                    identities.list().size() == 1
                            && identities.list().getFirst().role() == WebIdentityStore.Role.ADMINISTRATOR,
                    "first-run role fixed on backend");
            h.put("Cookie", created.headers.get("set-cookie").split(";")[0]);
            h.put("X-CSRF-Token", (String) ((Map<?, ?>) Json.parse(created.body)).get("csrf"));
            check(
                    request("GET", prefix + "api/session", null, h).status == 200,
                    "first-run account signs in after commit");
            check(
                    request("POST", prefix + "api/setup", form(fields), h).status == 403 && !security.setupRequired(),
                    "setup is one-time");
            var users = request("GET", prefix + "api/webui-users", null, h);
            var row = (Map<?, ?>) ((List<?>) Json.parse(users.body)).getFirst();
            check(
                    row.get("revision") instanceof String
                            && !users.body.contains("verifier")
                            && !users.body.contains("salt"),
                    "exact revisions without credential disclosure");
            var create = Map.of(
                    "username",
                    "WebViewer",
                    "password",
                    PASSWORD,
                    "passwordConfirmation",
                    PASSWORD,
                    "role",
                    "VIEWER",
                    "confirmation",
                    "webui-user-create");
            check(
                    request("POST", prefix + "api/webui-user-create", form(create), h).status == 200,
                    "administrator creates more WebUI accounts");
            // A named refusal carries 422, so the operator reads the rule instead of
            // the generic "refresh and verify the selection".
            var lastAdminRefusal = request(
                    "POST",
                    prefix + "api/webui-user-delete",
                    form(Map.of(
                            "username",
                            "FirstAdmin",
                            "revision",
                            row.get("revision"),
                            "nameConfirmation",
                            "FirstAdmin",
                            "confirmation",
                            "webui-user-delete")),
                    h);
            check(lastAdminRefusal.status == 422, "cannot revoke last administrator remotely");
            check(
                    String.valueOf(lastAdminRefusal.body).contains("at least one WebUI administrator"),
                    "the last-administrator refusal states the rule");
            var viewer = request(
                    "POST",
                    prefix + "api/login",
                    form(Map.of("username", "WebViewer", "password", PASSWORD)),
                    Map.of("Host", "127.0.0.1:" + port, "Origin", "http://127.0.0.1:" + port));
            var vh = new HashMap<>(h);
            vh.put("Cookie", viewer.headers.get("set-cookie").split(";")[0]);
            vh.put("X-CSRF-Token", (String) ((Map<?, ?>) Json.parse(viewer.body)).get("csrf"));
            check(
                    request("GET", prefix + "api/webui-users", null, vh).status == 403
                            && request("POST", prefix + "api/webui-user-create", form(create), vh).status == 403,
                    "viewer cannot inspect or manage WebUI identities");
            identities.revoke("FirstAdmin");
            identities.revoke("WebViewer");
            check(
                    !security.setupRequired() && !new WebSecurity(settings, identities, data).setupRequired(),
                    "empty accounts after revocation never reopen first-run setup");
        }
        cookie = null;
        csrf = null;
    }

    private static void httpMode(Path root, Path news, Path frontend, WebIdentityStore identities, AdminService service)
            throws Exception {
        String origin = "http://192.168.1.50:8080";
        Path noProxyKey = root.resolve("http-without-proxy-key");
        var clock = new AtomicLong(System.currentTimeMillis());
        var security = new WebSecurity(new WebSettings(true, origin, "http"), identities, noProxyKey, clock::get);
        check(!Files.exists(noProxyKey), "direct HTTP needs no proxy key or proxy configuration");
        var headers = new HashMap<String, String>();
        headers.put("Host", "192.168.1.50:8080");
        headers.put("Origin", origin);
        try (var http = NewsServer.start(
                InetAddress.getLoopbackAddress(),
                0,
                news,
                x -> {},
                new AdminHandler(security, identities, service, frontend))) {
            port = http.port();
            String prefix = security.adminPrefix();
            var front = request("GET", prefix, null, headers);
            check(
                    front.status == 200
                            && !front.headers.containsKey("strict-transport-security")
                            && front.headers.containsKey("content-security-policy"),
                    "HTTP frontend keeps CSP without HSTS");
            check(
                    request("GET", "/news/public.png", null, Map.of()).status == 200,
                    "HTTP mode shares the public News listener");
            check(
                    request("GET", prefix + "api/status", null, headers).status == 401,
                    "HTTP API still requires authentication");
            var bad = new HashMap<>(headers);
            bad.put("Host", "attacker.example");
            check(request("GET", prefix, null, bad).status == 403, "HTTP Host allowlist");
            bad = new HashMap<>(headers);
            bad.put("Origin", "http://attacker.example");
            check(
                    request(
                                            "POST",
                                            prefix + "api/login",
                                            form(Map.of("username", "administrator", "password", PASSWORD)),
                                            bad)
                                    .status
                            == 403,
                    "HTTP cross-origin login rejected");
            bad = new HashMap<>(headers);
            bad.remove("Origin");
            check(
                    request(
                                            "POST",
                                            prefix + "api/login",
                                            form(Map.of("username", "administrator", "password", PASSWORD)),
                                            bad)
                                    .status
                            == 403,
                    "HTTP login requires Origin");
            for (String header : List.of(
                    "Forwarded", "X-Forwarded-For", "X-Forwarded-Host", "X-Forwarded-Proto", "X-Tortodrone-Proxy")) {
                bad = new HashMap<>(headers);
                bad.put(header, "spoofed");
                check(request("GET", prefix, null, bad).status == 403, "HTTP rejects proxy assertions: " + header);
            }
            var login = request(
                    "POST",
                    prefix + "api/login",
                    form(Map.of("username", "administrator", "password", PASSWORD)),
                    headers);
            check(login.status == 200, "direct HTTP administrator login");
            String set = login.headers.get("set-cookie");
            check(
                    set.startsWith("tortodrone-http=")
                            && set.contains("HttpOnly")
                            && set.contains("SameSite=Strict")
                            && set.contains("Path=" + prefix)
                            && !set.contains("Secure")
                            && !set.contains("Domain="),
                    "HTTP-compatible host-only session cookie scoped to secret admin prefix");
            var authenticated = new HashMap<>(headers);
            authenticated.put("Cookie", set.split(";")[0]);
            String csrf = (String) ((Map<?, ?>) Json.parse(login.body)).get("csrf");
            check(request("GET", prefix + "api/status", null, authenticated).status == 200, "HTTP session round trip");
            var quoted = new HashMap<>(authenticated);
            String pair = authenticated.get("Cookie");
            int equals = pair.indexOf('=');
            quoted.put("Cookie", pair.substring(0, equals + 1) + "\"" + pair.substring(equals + 1) + "\"");
            check(request("GET", prefix + "api/status", null, quoted).status == 200, "quoted session cookie accepted");
            quoted.put("Cookie", "$Version=\"1\"\r\nCookie: " + quoted.get("Cookie"));
            check(
                    request("GET", prefix + "api/status", null, quoted).status == 200,
                    "split Cookie headers preserve the unique session");
            var duplicate = new HashMap<>(authenticated);
            duplicate.put("Cookie", pair + "\r\nCookie: " + pair);
            check(
                    request("GET", prefix + "api/status", null, duplicate).status == 401,
                    "duplicate session cookies remain rejected");
            check(
                    request("POST", prefix + "api/logout", "", authenticated).status == 403,
                    "HTTP session still requires CSRF");
            var wrongName = new HashMap<>(authenticated);
            wrongName.put("Cookie", authenticated.get("Cookie").replace("tortodrone-http=", "__Secure-tortodrone="));
            check(
                    request("GET", prefix + "api/status", null, wrongName).status == 401,
                    "HTTP and HTTPS cookie names remain separate");
            authenticated.put("X-CSRF-Token", csrf);
            var logout = request("POST", prefix + "api/logout", "", authenticated);
            check(
                    logout.status == 200 && logout.headers.get("set-cookie").contains("Max-Age=0"),
                    "HTTP logout clears cookie");
            check(
                    request("GET", prefix + "api/status", null, authenticated).status == 401,
                    "HTTP logout revokes server session");
            login = request(
                    "POST", prefix + "api/login", form(Map.of("username", "viewer", "password", PASSWORD)), headers);
            check(login.status == 200, "HTTP viewer login");
            authenticated.put("Cookie", login.headers.get("set-cookie").split(";")[0]);
            authenticated.put("X-CSRF-Token", (String) ((Map<?, ?>) Json.parse(login.body)).get("csrf"));
            check(request("GET", prefix + "api/status", null, authenticated).status == 200, "HTTP viewer monitoring");
            check(
                    request("POST", prefix + "api/stop", form(Map.of("confirmation", "stop")), authenticated).status
                            == 403,
                    "HTTP role authorization remains enforced");
            clock.addAndGet(31 * 60_000);
            check(request("GET", prefix + "api/status", null, authenticated).status == 401, "HTTP idle expiration");
        }
    }

    private static void automaticHttpMode(
            Path root, Path news, Path frontend, WebIdentityStore identities, AdminService service) throws Exception {
        Path config = root.resolve("automatic-http.yml");
        Files.writeString(
                config,
                "server-ip: 0.0.0.0\nwebui-enabled: true\nwebui-public-url: http://0.0.0.0\nwebui/content_url-port: 0\nwebui-tls-mode: http\n");
        var settings = org.tortodrone.core.config.ServerSettings.read(config);
        var security = new WebSecurity(settings.webui(), identities, root.resolve("automatic-without-proxy-key"));
        try (var http = NewsServer.start(
                InetAddress.getByName(settings.bind()),
                settings.httpPort(),
                news,
                x -> {},
                new AdminHandler(security, identities, service, frontend))) {
            port = http.port();
            String prefix = security.adminPrefix();
            String prefixNoSlash = prefix.substring(0, prefix.length() - 1);
            String authority = "127.0.0.1:" + port;
            var headers = new HashMap<String, String>();
            headers.put("Host", authority);
            headers.put("Origin", "http://" + authority);
            check(
                    request("GET", prefix, null, headers).status == 200,
                    "automatic mode accepts concrete connection address");
            var rootPage = request("GET", "/", null, headers);
            check(
                    rootPage.status == 200 && rootPage.body.contains("Player Portal"),
                    "root serves player portal directly on the same listener");
            var noSlash = request("GET", prefixNoSlash, null, headers);
            check(
                    noSlash.status == 302 && prefix.equals(noSlash.headers.get("location")),
                    "secret admin path without trailing slash redirects to secret prefix");
            check(request("GET", "/admin", null, headers).status == 404, "bare /admin returns plain 404");
            check(request("GET", "/admin/", null, headers).status == 404, "/admin/ returns plain 404");
            check(request("POST", "/", form(Map.of()), headers).status == 405, "root accepts navigation only");
            check(request("GET", "/missing", null, headers).status == 404, "root context does not expose other files");
            check(
                    request("GET", "/news/public.png", null, Map.of()).status == 200,
                    "automatic WebUI and News share one port");
            var bad = new HashMap<>(headers);
            bad.put("Host", "attacker.example:" + port);
            bad.put("Origin", "http://attacker.example:" + port);
            check(
                    request("GET", prefix, null, bad).status == 403,
                    "automatic mode rejects arbitrary matching Host/Origin pairs");
            check(request("GET", "/", null, bad).status == 403, "root preserves Host validation");
            bad = new HashMap<>(headers);
            bad.put("Host", "0.0.0.0:" + port);
            bad.put("Origin", "http://0.0.0.0:" + port);
            check(request("GET", prefix, null, bad).status == 403, "wildcard is configuration, never a browser Host");
            bad = new HashMap<>(headers);
            bad.put("Host", "127.0.0.1:" + (port == 65535 ? 65534 : port + 1));
            check(request("GET", prefix, null, bad).status == 403, "automatic mode validates actual listener port");
            bad = new HashMap<>(headers);
            bad.put("Origin", "http://attacker.example:" + port);
            check(
                    request(
                                            "POST",
                                            prefix + "api/login",
                                            form(Map.of("username", "administrator", "password", PASSWORD)),
                                            bad)
                                    .status
                            == 403,
                    "automatic mode keeps Origin protection");
            bad = new HashMap<>(headers);
            bad.put("X-Forwarded-Host", authority);
            check(request("GET", prefix, null, bad).status == 403, "automatic mode rejects forwarded authority");
            var login = request(
                    "POST",
                    prefix + "api/login",
                    form(Map.of("username", "administrator", "password", PASSWORD)),
                    headers);
            check(login.status == 200, "automatic-address login");
            headers.put("Cookie", login.headers.get("set-cookie").split(";")[0]);
            headers.put("X-CSRF-Token", (String) ((Map<?, ?>) Json.parse(login.body)).get("csrf"));
            check(
                    request("GET", prefix + "api/status", null, headers).status == 200,
                    "automatic-address authenticated session");
            check(request("POST", prefix + "api/logout", "", headers).status == 200, "automatic-address logout");
            check(
                    request("GET", prefix + "api/status", null, headers).status == 401,
                    "automatic-address logout revokes session");
            var localhost = Map.of("Host", "localhost:" + port, "Origin", "http://localhost:" + port);
            check(request("GET", prefix, null, localhost).status == 200, "loopback localhost alias accepted");
            var otherAddress = Map.of("Host", "127.0.0.2:" + port, "Origin", "http://127.0.0.2:" + port);
            check(
                    request("GET", prefix, null, otherAddress).status == 403,
                    "Host must match the destination interface");
            check(
                    requestTo(InetAddress.ofLiteral("127.0.0.2"), "GET", prefix, null, otherAddress).status == 200,
                    "one wildcard listener accepts another concrete local address");
        }
    }

    private static void playerPortal(Path data, AccountStore accounts, WebSecurity security, AtomicLong clock)
            throws Exception {
        // Player registration creates a regular game account immediately usable for game login.
        check(
                request(
                                        "POST",
                                        "/api/register",
                                        form(Map.of(
                                                "username",
                                                "PlayerOne",
                                                "password",
                                                "player-pass-1",
                                                "passwordConfirmation",
                                                "mismatch")),
                                        headers())
                                .status
                        == 400,
                "player registration requires matching confirmation");
        var reg = request(
                "POST",
                "/api/register",
                form(Map.of(
                        "username", "PlayerOne", "password", "player-pass-1", "passwordConfirmation", "player-pass-1")),
                headers());
        check(reg.status == 200, "player registration succeeds: " + reg.body);
        String playerCookieHeader = reg.headers.get("set-cookie");
        check(
                playerCookieHeader.startsWith("__Secure-tortodrone-player=")
                        && playerCookieHeader.contains("HttpOnly")
                        && playerCookieHeader.contains("SameSite=Strict")
                        && playerCookieHeader.contains("Path=/"),
                "player cookie uses a separate cookie name");
        var regBody = (Map<?, ?>) Json.parse(reg.body);
        check(
                Boolean.FALSE.equals(regBody.get("gameMaster")) && !regBody.containsKey("adminUrl"),
                "registered player is non-GM and never receives adminUrl");
        var gameAuth = accounts.login("PlayerOne", Passwords.transform("player-pass-1".toCharArray()));
        check(
                gameAuth.account() != null && !gameAuth.account().gameMaster(),
                "registered portal account immediately passes game authentication as non-GM");
        String playerCookie = playerCookieHeader.split(";")[0];
        String playerCsrf = (String) regBody.get("csrf");
        var playerHeaders = headers();
        playerHeaders.put("Cookie", playerCookie);
        playerHeaders.put("X-CSRF-Token", playerCsrf);
        // Cross-surface cookie isolation: player cookie cannot touch admin APIs; admin cookie cannot touch player APIs.
        check(
                request("GET", adminPrefix + "api/status", null, playerHeaders).status == 401,
                "player session cookie is rejected by admin API");
        login("administrator");
        check(
                request("GET", "/api/characters", null, authenticated()).status == 401,
                "admin session cookie is rejected by player API");

        // Second player account to test strict ownership isolation.
        accounts.create("PlayerTwo", "player-pass-2".toCharArray(), false);
        int playerTwoId = accounts.list().stream()
                .filter(a -> a.username().equals("PlayerTwo"))
                .findFirst()
                .orElseThrow()
                .id();
        var db = new org.tortodrone.storage.Database(data, false);
        var p1Chars = new CharacterStore(db, gameAuth.account().id(), "PlayerOne", ItemCatalog.starter());
        var knightOne = p1Chars.create(new org.tortodrone.core.character.Knight(
                0,
                "KnightOne",
                "Gear/Helm/Spiral Sallet (Blue)",
                "Gear/Armor/Spiral Culet (Blue)",
                null,
                null,
                "Blue",
                1,
                2,
                0,
                0));
        p1Chars.create(new org.tortodrone.core.character.Knight(
                0,
                "KnightTwo",
                "Gear/Helm/Spiral Sallet (Blue)",
                "Gear/Armor/Spiral Culet (Blue)",
                null,
                null,
                "Blue",
                1,
                2,
                0,
                0));
        new CharacterStore(db, playerTwoId, "PlayerTwo", ItemCatalog.starter())
                .create(new org.tortodrone.core.character.Knight(
                        0,
                        "OtherKnight",
                        "Gear/Helm/Spiral Sallet (Blue)",
                        "Gear/Armor/Spiral Culet (Blue)",
                        null,
                        null,
                        "Blue",
                        1,
                        2,
                        0,
                        0));
        // Guild membership and item caps are part of the detail header and gear cells,
        // so KnightOne joins a real guild before the read-only view is requested.
        db.setCurrency("PlayerOne", knightOne.name(), gameAuth.account().id(), -1, Currency.CROWNS, 5_000);
        db.setCurrency("PlayerOne", knightOne.name(), gameAuth.account().id(), -1, Currency.ENERGY, 500);
        accounts.guilds().form(gameAuth.account().id(), knightOne.id(), 1, "Oracion");
        // A starter Sprite gives the detail view the abilities, harness and appetite the
        // card under the gear grid presents.
        var knightProfile = db.worldProfile(gameAuth.account().id(), knightOne.id(), -1);
        accounts.progress(
                "PlayerOne",
                knightOne.name(),
                null,
                null,
                null,
                gameAuth.account().id(),
                knightProfile.worldId(),
                "Drakon");
        var list = request("GET", "/api/characters", null, playerHeaders);
        var listJson = (Map<?, ?>) Json.parse(list.body);
        var chars = (List<?>) listJson.get("characters");
        check(
                list.status == 200
                        && ((Number) listJson.get("maxSlots")).intValue() == CharacterStore.MAX_KNIGHTS
                        && chars.size() == 2
                        && !list.body.contains("OtherKnight"),
                "player sees only own knights with maxSlots=" + CharacterStore.MAX_KNIGHTS);
        var detail = request("GET", "/api/character?name=KnightOne", null, playerHeaders);
        check(
                detail.status == 200
                        && detail.body.contains("\"equipment\"")
                        && detail.body.contains("\"loadouts\"")
                        && detail.body.contains("\"inventory\"")
                        && detail.body.contains("\"guild\":\"Oracion\"")
                        && detail.body.contains("\"sprites\"")
                        && detail.body.contains("\"levels\"")
                        && detail.body.contains("\"progression\"")
                        && detail.body.contains("\"harness\":\"Iron Harness\"")
                        && detail.body.contains("\"appetite\":true")
                        // The card's pill bar reads the native point count, and a Sprite
                        // with no chosen perk sends no art key instead of a placeholder.
                        && detail.body.contains("\"appetitePoints\":5")
                        && detail.body.contains("\"perkIcon\":\"\"")
                        // This fixture has no client presentation pack, so the card keeps
                        // its empty ability list rather than inventing names.
                        && detail.body.contains("\"skills\":[]")
                        && !detail.body.contains("accountId"),
                "read-only character view returns player-appropriate equipment, loadouts and inventory");
        check(
                request("GET", "/api/character?name=OtherKnight", null, playerHeaders).status == 404,
                "player cannot read another account's knight");
        check(
                request("POST", "/api/character", form(Map.of("name", "KnightOne")), playerHeaders).status == 404,
                "character detail has no write route");

        // Concurrent second web session for PlayerOne to test session reissue vs invalidation.
        var secondLogin = request(
                "POST", "/api/login", form(Map.of("username", "PlayerOne", "password", "player-pass-1")), headers());
        check(secondLogin.status == 200, "second player web session login");
        var secondHeaders = headers();
        secondHeaders.put("Cookie", secondLogin.headers.get("set-cookie").split(";")[0]);
        secondHeaders.put("X-CSRF-Token", (String) ((Map<?, ?>) Json.parse(secondLogin.body)).get("csrf"));

        // Character deletion validation, in-game disconnect, and session reissue.
        check(
                request(
                                        "POST",
                                        "/api/character-delete",
                                        form(Map.of("name", "KnightOne", "nameConfirmation", "knightone")),
                                        playerHeaders)
                                .status
                        == 400,
                "wrong-case character delete confirmation rejected");
        check(
                request(
                                        "POST",
                                        "/api/character-delete",
                                        form(Map.of("name", "OtherKnight", "nameConfirmation", "OtherKnight")),
                                        playerHeaders)
                                .status
                        == 404,
                "player cannot delete another account's knight");
        var socket = new java.net.Socket();
        try (var ignoredLease = accounts.attach(gameAuth.account(), socket)) {
            var deleted = request(
                    "POST",
                    "/api/character-delete",
                    form(Map.of("name", "KnightOne", "nameConfirmation", "KnightOne")),
                    playerHeaders);
            check(
                    deleted.status == 200 && socket.isClosed(),
                    "exact name confirmation deletes knight and disconnects active in-game session");
            check(
                    request("GET", "/api/characters", null, secondHeaders).status == 401,
                    "deleting a knight ends other web sessions for that account");
            var deleteBody = (Map<?, ?>) Json.parse(deleted.body);
            var reissuedSession = (Map<?, ?>) deleteBody.get("session");
            playerHeaders.put("Cookie", deleted.headers.get("set-cookie").split(";")[0]);
            playerHeaders.put("X-CSRF-Token", (String) reissuedSession.get("csrf"));
        }
        var afterDelete = request("GET", "/api/characters", null, playerHeaders);
        check(
                afterDelete.status == 200
                        && !afterDelete.body.contains("KnightOne")
                        && afterDelete.body.contains("KnightTwo"),
                "reissued caller session stays signed in and sees updated character list");

        // Password change requires current password, reissues caller session, and ends other sessions.
        var thirdLogin = request(
                "POST", "/api/login", form(Map.of("username", "PlayerOne", "password", "player-pass-1")), headers());
        var thirdHeaders = headers();
        thirdHeaders.put("Cookie", thirdLogin.headers.get("set-cookie").split(";")[0]);
        check(
                request(
                                        "POST",
                                        "/api/password",
                                        form(Map.of(
                                                "currentPassword",
                                                "wrong-current",
                                                "password",
                                                "player-pass-new",
                                                "passwordConfirmation",
                                                "player-pass-new")),
                                        playerHeaders)
                                .status
                        == 403,
                "password change rejects wrong current password");
        var pwChanged = request(
                "POST",
                "/api/password",
                form(Map.of(
                        "currentPassword",
                        "player-pass-1",
                        "password",
                        "player-pass-new",
                        "passwordConfirmation",
                        "player-pass-new")),
                playerHeaders);
        check(pwChanged.status == 200, "password change succeeds");
        check(
                accounts.login("PlayerOne", Passwords.transform("player-pass-1".toCharArray()))
                                        .account()
                                == null
                        && accounts.login("PlayerOne", Passwords.transform("player-pass-new".toCharArray()))
                                        .account()
                                != null,
                "game authentication reflects changed password");
        check(
                request("GET", "/api/session", null, thirdHeaders).status == 401,
                "password change ends other web sessions");
        playerHeaders.put("Cookie", pwChanged.headers.get("set-cookie").split(";")[0]);
        playerHeaders.put("X-CSRF-Token", (String) ((Map<?, ?>) Json.parse(pwChanged.body)).get("csrf"));
        check(
                request("GET", "/api/session", null, playerHeaders).status == 200,
                "caller keeps reissued session after password change");
        // External password change (e.g. console/admin) ends existing player web sessions too.
        accounts.setPassword(
                "PlayerOne",
                "external-reset-pw".toCharArray(),
                gameAuth.account().id());
        check(
                request("GET", "/api/session", null, playerHeaders).status == 401,
                "external password change invalidates active player web sessions");

        // GM game account receives adminUrl in /api/session, but admin panel still requires its own login.
        var gmLogin = request(
                "POST", "/api/login", form(Map.of("username", "Alice", "password", "game-password")), headers());
        check(gmLogin.status == 200, "GM game account signs into player portal");
        var gmBody = (Map<?, ?>) Json.parse(gmLogin.body);
        check(
                Boolean.TRUE.equals(gmBody.get("gameMaster")) && adminPrefix.equals(gmBody.get("adminUrl")),
                "authenticated GM receives secret adminUrl in player session");
        var gmHeaders = headers();
        gmHeaders.put("Cookie", gmLogin.headers.get("set-cookie").split(";")[0]);
        gmHeaders.put("X-CSRF-Token", (String) gmBody.get("csrf"));
        check(
                request("GET", adminPrefix + "api/status", null, gmHeaders).status == 401,
                "GM player session cannot bypass admin panel login");

        // Separate per-address rate-limit buckets for player login, player register, and admin login.
        String addr = "198.51.100.42";
        for (int i = 0; i < 10; i++) check(security.allowPlayerLogin(addr), "player login within bucket");
        check(!security.allowPlayerLogin(addr), "player login rate-limited");
        check(security.allowPlayerRegister(addr), "player register bucket independent of player login");
        check(security.allowLogin(addr), "admin login bucket independent of player login");
        for (int i = 0; i < 4; i++) check(security.allowPlayerRegister(addr), "player register within bucket");
        check(!security.allowPlayerRegister(addr), "player register rate-limited");
        clock.addAndGet(61_000);
        check(
                security.allowPlayerLogin(addr) && security.allowPlayerRegister(addr),
                "player rate-limit windows reset after one minute");
    }

    private static HashMap<String, String> headers() {
        var h = new HashMap<String, String>();
        h.put("Host", "admin.example");
        h.put("X-Tortodrone-Proxy", secret);
        h.put("X-Forwarded-Proto", "https");
        h.put("Origin", "https://admin.example");
        return h;
    }

    private static HashMap<String, String> authenticated() {
        var h = headers();
        if (cookie != null) h.put("Cookie", cookie);
        if (csrf != null) h.put("X-CSRF-Token", csrf);
        return h;
    }

    private static Response get(String route) throws Exception {
        return request("GET", adminPrefix + "api/" + route, null, authenticated());
    }

    private static Response post(String route, Map<String, ?> p) throws Exception {
        return request("POST", adminPrefix + "api/" + route, form(p), authenticated());
    }

    private static String form(Map<String, ?> p) {
        return p.entrySet().stream()
                .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "="
                        + URLEncoder.encode(e.getValue().toString(), StandardCharsets.UTF_8))
                .collect(java.util.stream.Collectors.joining("&"));
    }

    private static void login(String user) throws Exception {
        var r = post("login", Map.of("username", user, "password", PASSWORD));
        check(r.status == 200, "login " + user + ": " + r.body);
        String set = r.headers.get("set-cookie");
        check(
                set.contains("HttpOnly") && set.contains("Secure") && set.contains("SameSite=Strict"),
                "cookie protections");
        cookie = set.split(";")[0];
        csrf = (String) ((Map<?, ?>) Json.parse(r.body)).get("csrf");
    }

    private record Response(int status, Map<String, String> headers, String body) {}

    private static Response request(String method, String path, String body, Map<String, String> headers)
            throws Exception {
        return requestTo(InetAddress.getLoopbackAddress(), method, path, body, headers);
    }

    private static Response requestTo(
            InetAddress destination, String method, String path, String body, Map<String, String> headers)
            throws Exception {
        try (var socket = new Socket(destination, port)) {
            socket.setSoTimeout(10000);
            var out = socket.getOutputStream();
            byte[] bytes = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
            StringBuilder request = new StringBuilder(method + " " + path + " HTTP/1.1\r\nConnection: close\r\n");
            if (!headers.containsKey("Host")) request.append("Host: localhost\r\n");
            headers.forEach((k, v) -> request.append(k).append(": ").append(v).append("\r\n"));
            if (body != null)
                request.append("Content-Type: application/x-www-form-urlencoded;charset=UTF-8\r\nContent-Length: ")
                        .append(bytes.length)
                        .append("\r\n");
            out.write(request.append("\r\n").toString().getBytes(StandardCharsets.UTF_8));
            out.write(bytes);
            out.flush();
            String raw = new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            int split = raw.indexOf("\r\n\r\n");
            var lines = raw.substring(0, split).split("\r\n");
            var responseHeaders = new HashMap<String, String>();
            for (int i = 1; i < lines.length; i++) {
                int colon = lines[i].indexOf(':');
                responseHeaders.put(
                        lines[i].substring(0, colon).toLowerCase(Locale.ROOT),
                        lines[i].substring(colon + 1).strip());
            }
            return new Response(Integer.parseInt(lines[0].split(" ")[1]), responseHeaders, raw.substring(split + 4));
        }
    }
}
