package org.tortodrone.core.config;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Properties;
import java.util.function.Function;

/**
 * File ingestion for {@link ServerSettings}.
 *
 * <p>The settings record keeps the immutable values and their default constructors. This class
 * owns the bundled defaults, the optional YAML/properties overrides, the legacy {@code news-port}
 * reconciliation, every typed range check and the welcome/startup-map validation.
 */
final class ServerSettingsReader {
    private static final int MAX_WELCOME_CHARACTERS = 256;

    private ServerSettingsReader() {}

    /** Unified config/server.yml; preserve an existing properties-only deployment until migration. */
    public static Path defaultPath(Path deployment) throws IOException {
        Path yaml = deployment.resolve("config/server.yml"), old = deployment.resolve("data/server.properties");
        Path file = Files.exists(yaml) || !Files.exists(old) ? yaml : old;
        org.tortodrone.core.ContentFiles.safe(file);
        return file;
    }

    public static ServerSettings load(Path file) throws IOException {
        file = file.toAbsolutePath().normalize();
        org.tortodrone.core.ContentFiles.safe(file);
        if (!Files.exists(file)) {
            Files.createDirectories(file.getParent());
            try (InputStream source = ServerSettings.class.getResourceAsStream(
                    file.toString().endsWith(".yml") ? "/server.yml" : "/server.properties")) {
                if (source == null) throw new IOException("Missing bundled server.properties");
                Files.write(file, source.readAllBytes(), StandardOpenOption.CREATE_NEW);
            }
        }
        return read(file);
    }
    /** Read defaults and optional settings without creating configuration or persistent state. */
    public static Properties properties(Path file) throws IOException {
        return ingest(file).values();
    }

    /** Merged values plus the keys the operator (or environment) actually configured. */
    private record Ingested(Properties values, java.util.Set<String> configured) {}

    private static Ingested ingest(Path file) throws IOException {
        Properties defaults = new Properties();
        try (InputStream source = ServerSettings.class.getResourceAsStream("/server.properties")) {
            if (source == null) throw new IOException("Missing bundled server.properties");
            defaults.load(source);
        }
        Properties settings = new Properties();
        settings.putAll(defaults);
        Properties overrides = new Properties();
        org.tortodrone.core.ContentFiles.safe(file);
        if (Files.exists(file)) {
            if (file.toString().endsWith(".yml")) {
                for (var e : org.tortodrone.core.Yaml.read(file).entrySet()) {
                    if (java.util.Set.of("content-packs", "legacy-content").contains(e.getKey()))
                        throw new IOException(
                                file + ": pack settings are migration-only; use unified content directories");
                    if (!defaults.containsKey(e.getKey()) && !e.getKey().equals("news-port"))
                        throw new IOException(file + ": unknown server setting " + e.getKey());
                    if (!(e.getValue() instanceof String
                            || e.getValue() instanceof Number
                            || e.getValue() instanceof Boolean))
                        throw new IOException(file + ": expected scalar setting " + e.getKey());
                    overrides.setProperty(e.getKey(), e.getValue().toString());
                }
            } else overrides.putAll(org.tortodrone.core.ContentFiles.properties(file));
        }
        for (String name : overrides.stringPropertyNames())
            if (!defaults.containsKey(name) && !name.equals("news-port"))
                throw new IOException("Unknown server property: " + name);
        if (overrides.containsKey("news-port")) {
            int legacy = number(overrides, "news-port", 0, 65535);
            if (overrides.containsKey(ServerSettings.HTTP_PORT_SETTING)
                    && number(overrides, ServerSettings.HTTP_PORT_SETTING, 0, 65535) != legacy)
                throw new IOException("news-port and " + ServerSettings.HTTP_PORT_SETTING
                        + " configure the same listener and must agree; keep only " + ServerSettings.HTTP_PORT_SETTING);
            overrides.setProperty(ServerSettings.HTTP_PORT_SETTING, Integer.toString(legacy));
        }
        settings.putAll(overrides);
        return new Ingested(settings, overrides.stringPropertyNames());
    }

    public static ServerSettings read(Path file) throws IOException {
        return read(file, System::getenv);
    }

    /** Read with an explicit environment lookup so isolated checks can exclude host settings. */
    static ServerSettings read(Path file, Function<String, String> environment) throws IOException {
        Ingested ingested = ingest(file);
        Properties settings = ingested.values();
        String bind = value(settings, "server-ip");
        if (bind.isEmpty()) bind = "0.0.0.0";
        int port;
        try {
            port = Integer.parseInt(value(settings, "server-port"));
        } catch (NumberFormatException e) {
            throw new IOException("server-port must be an integer from 0 to 65535");
        }
        if (port < 0 || port > 65535) throw new IOException("server-port must be from 0 to 65535");
        int newsPort = number(settings, ServerSettings.HTTP_PORT_SETTING, 0, 65535);
        ServerSettings.LogMode logMode = switch (value(settings, "log-mode")) {
            case "normal" -> ServerSettings.LogMode.NORMAL;
            case "debug" -> ServerSettings.LogMode.DEBUG;
            default -> throw new IOException("log-mode must be normal or debug");
        };
        int maxClients;
        try {
            maxClients = Integer.parseInt(value(settings, "max-clients"));
        } catch (NumberFormatException invalid) {
            throw new IOException("max-clients must be an integer from 1 to 1024");
        }
        if (maxClients < 1 || maxClients > 1024) throw new IOException("max-clients must be from 1 to 1024");
        int partyMaxPlayers =
                number(settings, "party-max-players", 1, org.tortodrone.core.party.PartyView.MAX_CAPACITY);
        String packs = value(settings, "content-packs"), legacy = value(settings, "legacy-content");
        if (packs.isEmpty()) throw new IOException("content-packs must list at least one pack");
        if (!java.util.Set.of("auto", "disabled").contains(legacy))
            throw new IOException("legacy-content must be auto or disabled");
        return new ServerSettings(
                bind,
                port,
                newsPort,
                logMode,
                maxClients,
                partyMaxPlayers,
                number(settings, "log-max-mib", 1, 1024),
                number(settings, "log-retention", 1, 100),
                packs,
                legacy,
                startupMap(settings),
                welcomeMessage(settings),
                loginFocusIcon(settings),
                org.tortodrone.core.config.WebSettings.read(settings, newsPort),
                storage(settings, ingested.configured(), environment),
                simulation(settings));
    }

    /**
     * Resolve the durable-state target. An environment URL always selects an external server, so
     * disposable runs can override a deployment without editing it. Otherwise the file's
     * {@code storage-mode} decides, a legacy file with only {@code storage-url} stays external, and
     * a fresh deployment uses the bundled database.
     */
    private static StorageSettings storage(
            Properties settings, java.util.Set<String> configured, Function<String, String> environment)
            throws IOException {
        StorageSettings.Mode mode;
        if (storageOverride(StorageSettings.ENV_URL, "tortodrone.storage.url", environment) != null) {
            mode = StorageSettings.Mode.EXTERNAL;
        } else if (configured.contains("storage-mode")) {
            mode = switch (value(settings, "storage-mode")) {
                case "local" -> StorageSettings.Mode.LOCAL;
                case "external" -> StorageSettings.Mode.EXTERNAL;
                default -> throw new IOException("storage-mode must be local or external");
            };
        } else if (configured.contains("storage-url")) {
            mode = StorageSettings.Mode.EXTERNAL;
        } else {
            mode = StorageSettings.Mode.LOCAL;
        }
        try {
            return new StorageSettings(
                    mode,
                    storage(settings, "storage-url", StorageSettings.ENV_URL, "tortodrone.storage.url", environment),
                    storage(
                            settings,
                            "storage-username",
                            StorageSettings.ENV_USERNAME,
                            "tortodrone.storage.username",
                            environment),
                    storage(
                            settings,
                            "storage-password",
                            StorageSettings.ENV_PASSWORD,
                            "tortodrone.storage.password",
                            environment),
                    storage(
                            settings,
                            "storage-schema",
                            StorageSettings.ENV_SCHEMA,
                            "tortodrone.storage.schema",
                            environment),
                    number(settings, "storage-connections", 2, 64));
        } catch (IllegalArgumentException invalid) {
            throw new IOException(invalid.getMessage(), invalid);
        }
    }

    private static SimulationSettings simulation(Properties settings) throws IOException {
        int maxAlive = number(settings, "scene-max-alive-monsters", 1, 1024);
        int maxEngaged = number(settings, "scene-max-engaged-monsters", 1, maxAlive);
        return new SimulationSettings(
                number(settings, "scene-tick-millis", 10, 1000),
                number(settings, "scene-max-active", 1, 4096),
                number(settings, "scene-max-shot-actors", 1, 8192),
                maxAlive,
                maxEngaged,
                number(settings, "party-reconnect-grace-seconds", 0, 86_400) * 1000L);
    }

    private static String welcomeMessage(Properties settings) throws IOException {
        return welcomeMessage(value(settings, "welcome-message"));
    }

    /** Validate a configured welcome notice; the empty string disables it. */
    public static String welcomeMessage(String message) throws IOException {
        message = message == null ? "" : message.strip();
        if (message.codePointCount(0, message.length()) > MAX_WELCOME_CHARACTERS)
            throw new IOException("welcome-message must be at most " + MAX_WELCOME_CHARACTERS + " characters");
        for (int i = 0; i < message.length(); i++) {
            char c = message.charAt(i);
            if (Character.isISOControl(c)) throw new IOException("welcome-message must not contain control characters");
            if (Character.isHighSurrogate(c)) {
                if (++i >= message.length() || !Character.isLowSurrogate(message.charAt(i)))
                    throw new IOException("welcome-message must not contain invalid text");
            } else if (Character.isLowSurrogate(c))
                throw new IOException("welcome-message must not contain invalid text");
        }
        return message;
    }

    public static String startupMap(Path file) throws IOException {
        return startupMap(properties(file));
    }

    private static String loginFocusIcon(Properties settings) throws IOException {
        return loginFocusIcon(value(settings, "login-focus-icon"));
    }

    /** Validate a configured Uplink row icon; the empty string hides it. */
    public static String loginFocusIcon(String icon) throws IOException {
        icon = icon == null ? "" : icon.strip();
        if (icon.isEmpty()) return "";
        if (!ServerSettings.LOGIN_FOCUS_ICONS.contains(icon))
            throw new IOException("login-focus-icon must be a stock client icon or empty");
        return icon;
    }

    private static String startupMap(Properties settings) throws IOException {
        String map = value(settings, "startup-map");
        if (!map.matches("[a-z][a-z0-9_]{0,63}")) throw new IOException("startup-map must name a content/maps folder");
        return map;
    }

    private static int number(Properties settings, String key, int min, int max) throws IOException {
        try {
            int value = Integer.parseInt(value(settings, key));
            if (value >= min && value <= max) return value;
        } catch (NumberFormatException ignored) {
        }
        throw new IOException(key + " must be an integer from " + min + " to " + max);
    }

    /** A deployment environment variable overrides the file so disposable runs stay unedited. */
    private static String storage(
            Properties settings, String name, String environment, String property, Function<String, String> lookup) {
        String override = storageOverride(environment, property, lookup);
        return override == null ? value(settings, name) : override;
    }

    /** Environment first, then the matching JVM property; null when neither is set. */
    private static String storageOverride(String environment, String property, Function<String, String> lookup) {
        String override = lookup.apply(environment);
        if (override == null || override.isBlank()) override = System.getProperty(property);
        return override == null || override.isBlank() ? null : override.trim();
    }

    private static String value(Properties settings, String name) {
        return settings.getProperty(name).trim();
    }
}
