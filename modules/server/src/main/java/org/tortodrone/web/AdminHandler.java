package org.tortodrone.web;

import com.sun.net.httpserver.*;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.Semaphore;
import org.tortodrone.core.ContentFiles;

/** Shared WebUI HTTP handler: public player portal at / and secret-scoped administration under /admin/<secret>/. */
public final class AdminHandler implements HttpHandler {
    private final WebSecurity security;
    private final WebIdentityStore identities;
    private final AdminService service;
    private final PlayerApi playerApi;
    private final Path frontend;
    private final Semaphore requests = new Semaphore(8), logins = new Semaphore(2);

    public AdminHandler(WebSecurity security, WebIdentityStore identities, AdminService service, Path frontend) {
        this.security = security;
        this.identities = identities;
        this.service = service;
        this.playerApi = new PlayerApi(security, service);
        this.frontend = frontend;
    }

    @Override
    public void handle(HttpExchange e) throws IOException {
        try (e) {
            security.headers(e);
            if (!security.trusted(e)) {
                send(e, 403, Map.of("error", "Request does not match the configured WebUI transport and origin"));
                return;
            }
            if (!requests.tryAcquire()) {
                send(e, 503, Map.of("error", "Busy; retry shortly"));
                return;
            }
            try {
                handleTrusted(e);
            } catch (IllegalArgumentException invalid) {
                // A refused field and an unknown route are different problems: a typo in a link
                // must not read as "this form is wrong".
                String known = safeValidation(invalid.getMessage());
                if ("Unknown resource".equals(known)) {
                    // A typo in a link is not a field problem: answer the route
                    // question the client actually asked.
                    send(e, 404, Map.of("error", known));
                } else {
                    send(e, 400, Map.of("error", known == null ? "Invalid request fields" : known));
                }
            } catch (IOException invalid) {
                String message = safeValidation(invalid.getMessage());
                send(
                        e,
                        message == null ? 409 : 422,
                        Map.of(
                                "error",
                                message == null
                                        ? "Operation refused; refresh and verify the selection and values"
                                        : message));
            } catch (Exception failed) {
                send(e, 500, Map.of("error", "Administration operation unavailable"));
            } finally {
                requests.release();
            }
        }
    }
    /** Only fixed, reviewed validation messages cross the HTTP boundary; no filesystem/SQL details. */
    private static String safeValidation(String message) {
        if (message == null) return null;
        return switch (message) {
            case "Item cannot be equipped in that slot",
                    "Activate a slot upgrade first",
                    "No such owned item",
                    "Invalid item level or heat",
                    "Level is outside this item's progression table",
                    "Maximum-level items cannot store heat",
                    "Choose up to three distinct UVs valid for this item",
                    "Choose only one UV from each variant family",
                    "Use a PNG or JPEG filename",
                    "Invalid image encoding",
                    "Uploaded images must be at most 1 MiB",
                    "Image exceeds the 570 by 300 featured slot",
                    "News image library is full",
                    // Mail refusals are user-facing: an operator must see why a letter
                    // or a mailing was refused instead of a generic 409.
                    "Choose a supported sender",
                    "Crowns and energy cannot be negative",
                    "This mailing changed; reopen it",
                    "This mailing changed or was cancelled; reopen it",
                    "This mailing changed or was already cancelled; reopen it",
                    "Welcome mail is too long",
                    "Unknown knight",
                    "No such knight",
                    "Unknown mailing",
                    "Invalid gift list",
                    "Choose a valid delivery window",
                    "The mailing must end after it starts",
                    "The delivery window is too long",
                    "Sender name contains unsupported characters",
                    "Sender name must be at most 40 characters",
                    "Add at most 14 gift stacks",
                    "Choose a gift item",
                    "Gift quantities must be between 1 and 999",
                    "A mailing can carry at most 14 item units",
                    // Console refusals are read by an operator at a prompt, so the prompt's own
                    // words come back instead of the generic field-validation sentence.
                    "Unsupported command; use help",
                    "Invalid command",
                    "Repeat the exact command to confirm",
                    // The confirmation refusal is the sentence an operator needs: it
                    // names what was missing, not "invalid request fields".
                    "Confirmation did not match the action",
                    "Process shutdown confirmation required",
                    "Session already disconnected",
                    "Account name confirmation required",
                    "Knight name confirmation required",
                    "Username confirmation required",
                    "Invalid session",
                    "Unknown resource",
                    "Unknown action",
                    // A refused password is a field problem with its own sentence; the
                    // generic conflict advice does not apply to a form with no revision.
                    // The identity store's own rule, so the last administrator hears
                    // the rule instead of "refresh and verify the selection".
                    "Keep at least one WebUI administrator",
                    "Passwords need 8-128 characters",
                    "Passwords do not match",
                    "Password contains control characters",
                    "welcome-message must be at most 256 characters",
                    "welcome-message must not contain control characters",
                    "welcome-message must not contain invalid text",
                    "login-focus-icon must be a stock client icon or empty" -> message;
            case "e.existing_accessory" ->
                "An accessory already occupies that location. Remove attached accessories before adding a replacement.";
            case "e.cant_use_accessory" -> "This accessory is not compatible with the selected equipment.";
            default -> {
                // Two mail refusals name the field or the item they are about, so
                // they cannot be written as fixed cases. An operator who pasted an
                // invisible character must be told which field holds it.
                if (message.endsWith(" contains unsupported control characters"))
                    yield message.replace(
                            " contains unsupported control characters",
                            " contains a character the game cannot display. Remove it and save again.");
                if (message.startsWith("Gift is not grantable: "))
                    yield "This gift cannot be granted. Choose an item the game can deliver.";
                yield null;
            }
        };
    }

    private void handleTrusted(HttpExchange e) throws Exception {
        String path = e.getRequestURI().getRawPath();
        if (path.contains("%") || path.contains("..") || path.contains("\\") || path.contains("//")) {
            sendPlainNotFound(e);
            return;
        }
        boolean post = e.getRequestMethod().equals("POST");
        // HEAD answers like GET so probes and link checkers see the real headers.
        if (!post
                && !e.getRequestMethod().equals("GET")
                && !e.getRequestMethod().equals("HEAD")) {
            send(e, 405, Map.of("error", "Method not allowed"));
            return;
        }
        if (path.equals("/admin") || path.startsWith("/admin/")) {
            handleAdmin(e, path, post);
            return;
        }
        if (path.startsWith("/api/")) {
            String route = path.substring("/api/".length());
            int limit = 65536;
            var p = parameters(
                    post
                            ? body(e, limit)
                            : Objects.requireNonNullElse(e.getRequestURI().getRawQuery(), ""),
                    limit);
            playerApi.handle(e, route, post, p, remoteAddress(e));
            return;
        }
        if (path.equals("/") || path.startsWith("/assets/")) {
            if (post) {
                send(e, 405, Map.of("error", "Method not allowed"));
                return;
            }
            staticPublicFile(e, path);
            return;
        }
        sendPlainNotFound(e);
    }

    private void handleAdmin(HttpExchange e, String path, boolean post) throws Exception {
        if (path.equals("/admin") || path.equals("/admin/")) {
            sendPlainNotFound(e);
            return;
        }
        String rest = path.substring("/admin/".length());
        int slash = rest.indexOf('/');
        String candidate = slash < 0 ? rest : rest.substring(0, slash);
        if (!WebSecurity.equal(security.adminPath(), candidate)) {
            sendPlainNotFound(e);
            return;
        }
        if (slash < 0) {
            if (post) {
                send(e, 405, Map.of("error", "Method not allowed"));
                return;
            }
            e.getResponseHeaders().set("Location", security.adminPrefix());
            e.sendResponseHeaders(302, -1);
            return;
        }
        String sub = rest.substring(slash + 1);
        if (!sub.startsWith("api/")) {
            if (post) {
                send(e, 405, Map.of("error", "Method not allowed"));
                return;
            }
            staticAdminFile(e, sub);
            return;
        }
        String route = sub.substring("api/".length());
        int limit = route.equals("news-upload") ? 2 * 1024 * 1024 : 65536;
        var p = parameters(
                post
                        ? body(e, limit)
                        : Objects.requireNonNullElse(e.getRequestURI().getRawQuery(), ""),
                limit);
        if (route.equals("setup") && !post) {
            send(e, 200, Map.of("required", security.setupRequired()));
            return;
        }
        if (route.equals("setup") && post) {
            if (!security.allowLogin(remoteAddress(e)) || !logins.tryAcquire()) {
                send(e, 429, Map.of("error", "Setup rate limit; wait one minute"));
                return;
            }
            try {
                if (!p.text("password").equals(p.text("passwordConfirmation")))
                    throw new IllegalArgumentException("Passwords do not match");
                char[] password = p.text("password").toCharArray();
                WebSecurity.Session created;
                try {
                    created = security.setup(p.text("setupCode"), p.text("username"), password);
                } finally {
                    Arrays.fill(password, '\0');
                }
                if (created == null) {
                    identities.audit("anonymous", "setup", "", "denied");
                    send(e, 403, Map.of("error", "Setup code is incorrect or first-run setup has already completed"));
                    return;
                }
                security.cookie(e, created);
                send(e, 200, session(created));
                return;
            } finally {
                logins.release();
            }
        }
        if (route.equals("login") && post) {
            if (!security.allowLogin(remoteAddress(e)) || !logins.tryAcquire()) {
                send(e, 429, Map.of("error", "Login rate limit; wait one minute"));
                return;
            }
            try {
                char[] password = p.text("password").toCharArray();
                if (password.length > 128) throw new IllegalArgumentException();
                WebSecurity.Session s;
                try {
                    s = security.login(p.text("username"), password);
                } finally {
                    Arrays.fill(password, '\0');
                }
                identities.audit(
                        s == null ? "anonymous" : s.identity().username(),
                        "login",
                        "",
                        s == null ? "denied" : "authenticated");
                if (s == null) {
                    send(e, 401, Map.of("error", "Invalid credentials"));
                    return;
                }
                var old = security.session(e);
                if (old != null) security.logout(old);
                security.cookie(e, s);
                send(e, 200, session(s));
                return;
            } finally {
                logins.release();
            }
        }
        var s = security.session(e);
        if (s == null) {
            send(e, 401, Map.of("error", "Sign in required"));
            return;
        }
        if (post && !WebSecurity.equal(s.csrf(), e.getRequestHeaders().getFirst("X-CSRF-Token"))) {
            send(e, 403, Map.of("error", "CSRF validation failed"));
            return;
        }
        if (route.equals("session") && !post) {
            send(e, 200, session(s));
            return;
        }
        if (route.equals("logout") && post) {
            security.logout(s);
            security.cookie(e, null);
            send(e, 200, Map.of("ok", true));
            return;
        }
        var permission = AdminService.permission(route, post);
        if (!s.identity().role().permits(permission)) {
            identities.audit(s.identity().username(), route, "", "denied");
            send(e, 403, Map.of("error", "Role does not permit this operation"));
            return;
        }
        if (!post) {
            Object result = switch (route) {
                // `before` is the oldest id already on screen; the WebUI pages back with
                // it, because one 500-row page was the whole trail.
                case "audit" -> identities.audit(p.optional("before").isEmpty() ? 0 : p.number("before"));
                // Preserve all 64 revision bits across the JavaScript JSON boundary.
                case "webui-users" ->
                    identities.list().stream()
                            .map(id -> Map.of(
                                    "username",
                                    id.username(),
                                    "role",
                                    id.role(),
                                    "revision",
                                    Long.toString(id.revision())))
                            .toList();
                default -> service.read(route, p);
            };
            send(e, 200, result);
            return;
        }
        String target = route.equals("console") ? AdminConsole.auditTarget(p.optional("command")) : auditTarget(p);
        identities.audit(s.identity().username(), route, target, "requested");
        Object result;
        try {
            result = route.startsWith("webui-user-") ? identityChange(route, p, s.identity()) : service.write(route, p);
        } catch (Exception failure) {
            identities.audit(s.identity().username(), route, target, "refused");
            throw failure;
        }
        try {
            identities.audit(s.identity().username(), route, target, "committed");
        } catch (IOException auditFailure) {
            send(
                    e,
                    503,
                    Map.of("error", "Action completed but final audit recording failed. Refresh before retrying."));
            return;
        }
        send(e, 200, result);
    }

    /**
     * Names what was acted on, and nothing else.
     *
     * <p>The previous form always joined username, knight and id, so every route that sends none of
     * them recorded "::0" or "::999" and 54 of 71 real audit rows had an unreadable target. A target
     * that carries no information is worse than an empty one: the page chained links to nothing.
     */
    private static String auditTarget(AdminService.Input p) {
        String username = p.optional("username");
        String knight = p.optional("knight");
        if (!username.isEmpty()) return knight.isEmpty() ? username : username + ":" + knight;
        String subject = p.optional("subject");
        String id = p.optional("id");
        if (!id.isEmpty()) return subject.isEmpty() ? "mailing " + id : subject;
        return subject;
    }

    private Object identityChange(String route, AdminService.Input p, WebIdentityStore.Identity actor)
            throws IOException {
        if (!p.text("confirmation").equals(route)) throw new IllegalArgumentException("Confirmation did not match");
        switch (route) {
            case "webui-user-create", "webui-user-password" -> {
                if (!p.text("password").equals(p.text("passwordConfirmation")))
                    throw new IllegalArgumentException("Passwords do not match");
                char[] password = p.text("password").toCharArray();
                try {
                    if (route.equals("webui-user-create"))
                        identities.create(
                                actor, p.text("username"), password, WebIdentityStore.Role.valueOf(p.text("role")));
                    else identities.password(actor, p.text("username"), password, positiveRevision(p));
                } finally {
                    Arrays.fill(password, '\0');
                }
            }
            case "webui-user-role" ->
                identities.role(
                        actor, p.text("username"), WebIdentityStore.Role.valueOf(p.text("role")), positiveRevision(p));
            case "webui-user-delete" -> {
                if (!p.text("username").equals(p.text("nameConfirmation")))
                    throw new IllegalArgumentException("Username confirmation required");
                identities.remove(actor, p.text("username"), positiveRevision(p));
            }
            default -> throw new IllegalArgumentException("Unknown WebUI account action");
        }
        return Map.of("ok", true);
    }

    private static long positiveRevision(AdminService.Input p) {
        long revision = p.number("revision");
        if (revision < 1) throw new IllegalArgumentException("Invalid revision");
        return revision;
    }

    private static Object session(WebSecurity.Session s) {
        return Map.of(
                "username",
                s.identity().username(),
                "role",
                s.identity().role(),
                "csrf",
                s.csrf(),
                "expires",
                s.expires());
    }
    /** Stable throttle bucket per peer address; behind the TLS proxy every client shares the loopback peer's bucket. */
    private static String remoteAddress(HttpExchange e) {
        var address = e.getRemoteAddress();
        return address == null || address.getAddress() == null
                ? "unknown"
                : address.getAddress().getHostAddress();
    }

    private static boolean acceptsGzip(String header) {
        if (header == null) return false;
        for (String part : header.split(",")) {
            String value = part.trim().toLowerCase(Locale.ROOT);
            int semicolon = value.indexOf(';');
            String coding = (semicolon < 0 ? value : value.substring(0, semicolon)).trim();
            if (!coding.equals("gzip") && !coding.equals("*")) continue;
            // q=0 explicitly refuses the coding.
            return !(semicolon >= 0
                    && value.substring(semicolon + 1).replace(" ", "").equals("q=0"));
        }
        return false;
    }

    private static byte[] gzip(byte[] source) throws IOException {
        var buffer = new java.io.ByteArrayOutputStream(Math.max(64, source.length / 4));
        try (var stream = new java.util.zip.GZIPOutputStream(buffer)) {
            stream.write(source);
        }
        return buffer.toByteArray();
    }

    private static String body(HttpExchange e, int limit) throws IOException {
        if (!"application/x-www-form-urlencoded;charset=UTF-8"
                .equalsIgnoreCase(e.getRequestHeaders().getFirst("Content-Type"))) throw new IllegalArgumentException();
        byte[] b = e.getRequestBody().readNBytes(limit + 1);
        if (b.length > limit) throw new IllegalArgumentException("Request too large");
        return new String(b, StandardCharsets.UTF_8);
    }

    private static AdminService.Input parameters(String text, int limit) {
        if (text.length() > limit) throw new IllegalArgumentException();
        var result = new HashMap<String, String>();
        if (!text.isEmpty())
            for (String pair : text.split("&")) {
                int pos = pair.indexOf('=');
                if (pos < 1) throw new IllegalArgumentException();
                String key = URLDecoder.decode(pair.substring(0, pos), StandardCharsets.UTF_8),
                        value = URLDecoder.decode(pair.substring(pos + 1), StandardCharsets.UTF_8);
                if (result.putIfAbsent(key, value) != null || result.size() > 40) throw new IllegalArgumentException();
            }
        return new AdminService.Input(Map.copyOf(result));
    }

    private void staticPublicFile(HttpExchange e, String path) throws IOException {
        String name = path.equals("/") ? "index.html" : path.substring(1);
        String type = staticType(name);
        if (type == null) {
            sendPlainNotFound(e);
            return;
        }
        serveStaticFile(e, name, type);
    }

    private void staticAdminFile(HttpExchange e, String sub) throws IOException {
        String logical = sub.isEmpty() ? "index.html" : sub;
        String type = staticType(logical);
        if (type == null) {
            sendPlainNotFound(e);
            return;
        }
        serveStaticFile(e, "admin/app/" + logical, type);
    }

    private static String staticType(String name) {
        if (name.equals("index.html")) return "text/html; charset=utf-8";
        if (name.matches("assets/(?:[A-Za-z0-9_-]+/)*[A-Za-z0-9_.-]+")) {
            int dot = name.lastIndexOf('.');
            if (dot < 0) return null;
            String extension = name.substring(dot + 1).toLowerCase(Locale.ROOT);
            return switch (extension) {
                case "js" -> "text/javascript; charset=utf-8";
                case "css" -> "text/css; charset=utf-8";
                case "json" -> "application/json; charset=utf-8";
                case "png" -> "image/png";
                case "jpg", "jpeg" -> "image/jpeg";
                case "webp" -> "image/webp";
                case "svg" -> "image/svg+xml";
                case "woff2" -> "font/woff2";
                default -> null;
            };
        }
        return null;
    }

    private void serveStaticFile(HttpExchange e, String name, String type) throws IOException {
        Path file = ContentFiles.relative(frontend, name);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            sendPlainNotFound(e);
            return;
        }
        int limit = 2 * 1024 * 1024;
        if (Files.size(file) > limit) throw new IOException("Asset too large");
        byte[] b;
        try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            b = input.readNBytes(limit + 1);
        }
        if (b.length > limit) throw new IOException("Asset too large");
        e.getResponseHeaders().set("Content-Type", type);
        // The ETag below covers index.html too, so every document is revalidated
        // instead of guessed at by the browser, while hashed artwork stays
        // immutable for a year.
        e.getResponseHeaders()
                .set(
                        "Cache-Control",
                        name.matches("assets/game/icons/[a-f0-9]{64}\\.(?:png|webp)")
                                ? "private, max-age=31536000, immutable"
                                : "private, max-age=0, must-revalidate");
        // Text assets compress well; the pack is a few hundred kilobytes of
        // JavaScript and CSS that a browser reads on every cold start.
        boolean compressible = b.length > 1024
                && !type.startsWith("image/")
                && !type.startsWith("font/")
                && acceptsGzip(e.getRequestHeaders().getFirst("Accept-Encoding"));
        // Hash the response snapshot: a second file read can race an atomic asset
        // replacement. The encoding is part of the tag so a cache never mixes the
        // two representations.
        String etag;
        try {
            etag = "\""
                    + HexFormat.of()
                            .formatHex(java.security.MessageDigest.getInstance("SHA-256")
                                    .digest(b))
                    + (compressible ? "-gzip\"" : "\"");
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
        e.getResponseHeaders().set("ETag", etag);
        if (compressible) e.getResponseHeaders().set("Vary", "Accept-Encoding");
        if (etag.equals(e.getRequestHeaders().getFirst("If-None-Match"))) {
            e.sendResponseHeaders(304, -1);
            return;
        }
        byte[] payload = compressible ? gzip(b) : b;
        if (compressible) e.getResponseHeaders().set("Content-Encoding", "gzip");
        if (e.getRequestMethod().equals("HEAD")) {
            e.getResponseHeaders().set("Content-Length", Integer.toString(payload.length));
            e.sendResponseHeaders(200, -1);
            return;
        }
        e.sendResponseHeaders(200, payload.length == 0 ? -1 : payload.length);
        if (payload.length > 0) e.getResponseBody().write(payload);
    }

    private static void sendPlainNotFound(HttpExchange e) throws IOException {
        byte[] b = "Not found\n".getBytes(StandardCharsets.UTF_8);
        e.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
        e.getResponseHeaders().set("Cache-Control", "no-store");
        if (e.getRequestMethod().equals("HEAD")) {
            e.getResponseHeaders().set("Content-Length", Integer.toString(b.length));
            e.sendResponseHeaders(404, -1);
            return;
        }
        e.sendResponseHeaders(404, b.length);
        e.getResponseBody().write(b);
    }

    static void send(HttpExchange e, int status, Object result) throws IOException {
        byte[] b = WebJson.encode(result).getBytes(StandardCharsets.UTF_8);
        e.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        // Session-scoped answers, including the server identity, are never cacheable.
        e.getResponseHeaders().set("Cache-Control", "no-store");
        if (e.getRequestMethod().equals("HEAD")) {
            e.getResponseHeaders().set("Content-Length", Integer.toString(b.length));
            e.sendResponseHeaders(status, -1);
            return;
        }
        e.sendResponseHeaders(status, b.length);
        e.getResponseBody().write(b);
    }
}
