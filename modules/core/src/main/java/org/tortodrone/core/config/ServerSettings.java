package org.tortodrone.core.config;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Properties;
import java.util.function.Function;

/** Listener, logging, chat notice and initial map settings; legacy selection is migration-only. */
public record ServerSettings(
        String bind,
        int port,
        int newsPort,
        LogMode logMode,
        int maxClients,
        int partyMaxPlayers,
        int logMaxMiB,
        int logRetention,
        String contentPacks,
        String legacyContent,
        String startupMap,
        String welcomeMessage,
        org.tortodrone.core.config.WebSettings webui,
        StorageSettings storage,
        SimulationSettings simulation) {
    /** Printed once in the chat log when a knight first enters the world after login; empty disables it. */
    public static final String DEFAULT_WELCOME_MESSAGE = "Welcome to Tortodrone!";
    /** Stock parties are four; the client draws more, so only the default follows the original. */
    public static final int DEFAULT_PARTY_MAX_PLAYERS = 4;

    public ServerSettings(
            String bind,
            int port,
            int newsPort,
            LogMode mode,
            int clients,
            int maxMiB,
            int retention,
            String packs,
            String legacy,
            String startupMap) {
        this(
                bind,
                port,
                newsPort,
                mode,
                clients,
                DEFAULT_PARTY_MAX_PLAYERS,
                maxMiB,
                retention,
                packs,
                legacy,
                startupMap,
                DEFAULT_WELCOME_MESSAGE,
                org.tortodrone.core.config.WebSettings.DISABLED);
    }
    /** Explicit storage target omitted from simplified fixtures; environment/defaults apply. */
    public ServerSettings(
            String bind,
            int port,
            int newsPort,
            LogMode logMode,
            int maxClients,
            int partyMaxPlayers,
            int logMaxMiB,
            int logRetention,
            String contentPacks,
            String legacyContent,
            String startupMap,
            String welcomeMessage,
            org.tortodrone.core.config.WebSettings webui) {
        this(
                bind,
                port,
                newsPort,
                logMode,
                maxClients,
                partyMaxPlayers,
                logMaxMiB,
                logRetention,
                contentPacks,
                legacyContent,
                startupMap,
                welcomeMessage,
                webui,
                StorageSettings.DEFAULTS,
                SimulationSettings.DEFAULTS);
    }

    /** One port shared by the WebUI and stock-client content_url News images. */
    public static final String HTTP_PORT_SETTING = "webui/content_url-port";

    public static final int DEFAULT_HTTP_PORT = 8080;
    public static final int DEFAULT_NEWS_PORT = DEFAULT_HTTP_PORT;

    public int httpPort() {
        return newsPort;
    }

    public ServerSettings(
            String bind, int port, LogMode mode, int clients, int maxMiB, int retention, String packs, String legacy) {
        this(bind, port, DEFAULT_NEWS_PORT, mode, clients, maxMiB, retention, packs, legacy, "haven");
    }

    public ServerSettings(String bind, int port, LogMode mode, int clients, int maxMiB, int retention) {
        this(bind, port, mode, clients, maxMiB, retention, "vanilla", "auto");
    }

    public ServerSettings(String bind, int port, LogMode mode, int clients) {
        this(bind, port, mode, clients, 10, 5);
    }

    public enum LogMode {
        NORMAL,
        DEBUG
    }
    /** Unified config/server.yml; preserve an existing properties-only deployment until migration. */
    public static Path defaultPath(Path deployment) throws IOException {
        return ServerSettingsReader.defaultPath(deployment);
    }

    public static ServerSettings load(Path file) throws IOException {
        return ServerSettingsReader.load(file);
    }
    /** Read defaults and optional settings without creating configuration or persistent state. */
    public static Properties properties(Path file) throws IOException {
        return ServerSettingsReader.properties(file);
    }

    public static ServerSettings read(Path file) throws IOException {
        return ServerSettingsReader.read(file);
    }

    /** Read with an explicit environment lookup so isolated checks can exclude host settings. */
    static ServerSettings read(Path file, Function<String, String> environment) throws IOException {
        return ServerSettingsReader.read(file, environment);
    }
    /** Validate a configured welcome notice; the empty string disables it. */
    public static String welcomeMessage(String message) throws IOException {
        return ServerSettingsReader.welcomeMessage(message);
    }

    public static String startupMap(Path file) throws IOException {
        return ServerSettingsReader.startupMap(file);
    }
}
