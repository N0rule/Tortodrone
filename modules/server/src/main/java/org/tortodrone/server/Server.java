package org.tortodrone.server;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.PrivateKey;
import java.util.List;
import java.util.concurrent.Semaphore;
import org.tortodrone.account.AccountStore;
import org.tortodrone.core.config.ServerSettings;
import org.tortodrone.server.network.DatagramEndpoint;
import org.tortodrone.server.network.SecureHandshake;
import org.tortodrone.server.network.SessionLog;
import org.tortodrone.server.security.HandshakeKeys;

/** Standalone server entry point, independent of the game installation and launcher. */
public final class Server {
    private static final String STARTUP_BANNER = String.join(
            System.lineSeparator(),
            "  ______           __            __",
            " /_  __/___  _____/ /_____  ____/ /________  ____  ___",
            "  / / / __ \\/ ___/ __/ __ \\/ __  / ___/ __ \\/ __ \\/ _ \\",
            " / / / /_/ / /  / /_/ /_/ / /_/ / /  / /_/ / / / /  __/",
            "/_/  \\____/_/   \\__/\\____/\\__,_/_/   \\____/_/ /_/\\___/");

    public static void main(String[] args) {
        Thread.currentThread().setName("ServerMain");
        ServerLog log = null;
        int exitCode = 0;
        try {
            if (args.length == 1 && args[0].equals("--help")) {
                System.out.println(
                        "Usage: java -jar tortodrone.jar [--nogui] [--config path/to/server.yml] [--client path/to/Spiral Knights | --skip-client-assets] | --version | --help");
                System.out.println(
                        "Type help in the server terminal for commands. Manage accounts through WebUI or the server console.");
                return;
            }
            if (args.length == 1 && args[0].equals("--version")) {
                System.out.println("Tortodrone " + version());
                return;
            }
            Path location = Path.of(Server.class
                    .getProtectionDomain()
                    .getCodeSource()
                    .getLocation()
                    .toURI());
            Path directory = Files.isDirectory(location) ? location : location.getParent();
            Path dataDirectory = directory.resolve("data").toAbsolutePath().normalize();
            ServerOptions options = ServerOptions.parse(args, ServerSettings.defaultPath(directory));
            Path config = options.config();
            Files.createDirectories(dataDirectory);
            try (FileChannel channel = FileChannel.open(
                            dataDirectory.resolve("server.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                    FileLock lock = channel.tryLock()) {
                if (lock == null) throw new IOException("Another server is using this JAR's data directory");
                log = new ServerLog(dataDirectory.resolve("logs"));
                log.banner(STARTUP_BANNER);
                log.info("Starting Tortodrone server version " + version() + " | Tested client version "
                        + testedClientVersion());
                logCollector(log);
                ServerSettings settings = ServerSettings.load(config);
                log.setDebugEnabled(settings.logMode() == ServerSettings.LogMode.DEBUG);
                log.debug("Log mode: " + settings.logMode().name().toLowerCase(java.util.Locale.ROOT));
                log.debug("Configuration: " + config.toAbsolutePath().normalize());
                log.debug("Data directory: " + dataDirectory);
                log.configure(settings.logMaxMiB() * 1048576L, settings.logRetention());
                if (settings.webui().enabled())
                    ClientArtworkSetup.prepare(
                            directory, options.client(), options.skipClientAssets(), log::info, log::warn);
                ServerControl control = new ServerControl(version(), dataDirectory);
                var content = org.tortodrone.resources.ContentManager.load(directory, settings);
                try (var storage = ServerStorage.open(dataDirectory, settings.storage(), log::info);
                        var adminAccounts = new AccountStore(
                                dataDirectory, true, content.items(), content.town(), storage.config())) {
                    WebFrontend frontend = null;
                    try (var console = new ServerConsole(
                            adminAccounts,
                            log,
                            () -> {
                                if (settings.webui().enabled()) control.stop();
                                else control.exit();
                            },
                            () -> !control.exiting(),
                            control,
                            true)) {
                        com.sun.net.httpserver.HttpHandler handler = null;
                        String setupCode = null;
                        if (settings.webui().enabled()) {
                            frontend = WebFrontend.create(
                                    adminAccounts, control, log, directory, dataDirectory, config, content, settings);
                            setupCode = frontend.setupCode();
                            if (!settings.webui().directHttp())
                                log.info("WebUI proxy secret file: " + dataDirectory.resolve("webui-proxy.key"));
                            handler = frontend.handler();
                        }
                        // Finish identity schema initialization before the console can issue recovery commands.
                        console.start();
                        try (var http = NewsServer.start(
                                InetAddress.getByName(settings.bind()),
                                settings.httpPort(),
                                directory.resolve("content/shared/news"),
                                log::debug,
                                handler)) {
                            ServerLog startupLog = log;
                            String code = setupCode;
                            var codePrinted = new java.util.concurrent.atomic.AtomicBoolean();
                            List<String> portalUrls = handler == null
                                    ? List.of()
                                    : settings.webui().browserAddresses(http.address(), http.port());
                            String adminSuffix = frontend == null ? "" : "/admin/" + frontend.adminPath() + "/";
                            List<String> adminUrls = portalUrls.stream()
                                    .map(url -> url + adminSuffix)
                                    .toList();
                            console.setWebUiAdminUrls(adminUrls);
                            WebFrontend activeFrontend = frontend;
                            Runnable webReady = handler == null
                                    ? () -> {}
                                    : () -> {
                                        boolean pending = false;
                                        try {
                                            pending = activeFrontend != null && activeFrontend.setupRequired();
                                        } catch (IOException ignored) {
                                        }
                                        if (pending)
                                            startupLog.localNotice("WebUI Ready " + String.join(", ", adminUrls));
                                        else startupLog.info("WebUI Ready " + String.join(", ", portalUrls));
                                    };
                            Runnable setupNotice = () -> {
                                if (code != null && codePrinted.compareAndSet(false, true))
                                    startupLog.localNotice("WebUI first-run setup code: " + code);
                            };
                            if (handler == null) log.info("Shared HTTP listener: " + http.port() + "; WebUI disabled");
                            while (control.awaitStart(settings.webui().enabled())) {
                                try {
                                    run(
                                            settings,
                                            dataDirectory,
                                            log,
                                            control,
                                            console,
                                            content,
                                            adminAccounts,
                                            webReady,
                                            setupNotice);
                                    content = null;
                                } catch (Exception failed) {
                                    control.failed(failed);
                                    log.error(startupFailure(failed));
                                    webReady.run();
                                    setupNotice.run();
                                    if (!settings.webui().enabled()) throw failed;
                                } finally {
                                    control.stopped();
                                }
                            }
                        }
                    } finally {
                        if (frontend != null) frontend.close();
                    }
                }
            }
        } catch (Exception e) {
            String message = startupFailure(e);
            if (log == null) ServerLog.startupError(message);
            else log.error(message);
            exitCode = 1;
        } finally {
            if (log != null) log.close();
        }
        if (exitCode != 0) System.exit(exitCode);
    }

    /** Operator-facing startup error: the wrapper message plus the driver/root cause it hides. */
    static String startupFailure(Throwable failure) {
        String message = failure.getMessage() == null ? failure.toString() : failure.getMessage();
        Throwable root = failure;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        String cause = root.getMessage();
        if (root != failure && cause != null && !cause.isBlank() && !message.contains(cause))
            message += " (" + cause + ")";
        return "Server startup failed: " + message;
    }

    private static String version() throws IOException {
        return bundledText("/version.txt", "server version");
    }

    /**
     * Name the running collector so an operator can connect a brief tick stall to a GC pause.
     * The default G1 mixed collections can pause every scene for 80-300 ms; ZGC and Shenandoah
     * keep those pauses low, and the packaged launchers select ZGC.
     */
    private static void logCollector(ServerLog log) {
        var names = java.lang.management.ManagementFactory.getGarbageCollectorMXBeans().stream()
                .map(java.lang.management.GarbageCollectorMXBean::getName)
                .distinct()
                .toList();
        if (names.isEmpty()) return;
        String collectors = String.join(", ", names);
        if (names.stream().anyMatch(name -> name.contains("ZGC") || name.contains("Shenandoah")))
            log.info("Garbage collector: " + collectors);
        else
            log.warn(
                    "Garbage collector: " + collectors
                            + "; mixed collections can pause scene ticks for 80-300 ms. Start with tortodrone.sh/tortodrone.cmd or add -XX:+UseZGC for low pauses.");
    }

    private static String testedClientVersion() throws IOException {
        return bundledText("/tested-client-version.txt", "tested client version");
    }

    private static String bundledText(String resource, String label) throws IOException {
        try (var source = Server.class.getResourceAsStream(resource)) {
            if (source == null) throw new IOException("Missing bundled " + label);
            String value = new String(source.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).trim();
            if (value.isEmpty()) throw new IOException("Empty bundled " + label);
            return value;
        }
    }

    private static void run(
            ServerSettings settings,
            Path dataDirectory,
            ServerLog log,
            ServerControl control,
            ServerConsole console,
            org.tortodrone.resources.ContentRegistry initialContent,
            AccountStore accounts,
            Runnable webReady,
            Runnable setupNotice)
            throws Exception {
        long startup = System.nanoTime();
        hostDiagnostics(log);
        var content = initialContent == null
                ? org.tortodrone.resources.ContentManager.load(dataDirectory.getParent(), settings)
                : initialContent;
        org.tortodrone.world.SceneScheduler.shared()
                .configure(
                        settings.simulation().maxActiveScenes(),
                        settings.simulation().tickMillis());
        var scenes = org.tortodrone.world.SceneRegistry.create(content, settings.simulation());
        org.tortodrone.world.SceneRegistry.install(scenes);
        scenes.parties().capacity(settings.partyMaxPlayers());
        var catalog = content.items();
        for (String warning : content.warnings()) log.warn(warning);
        log.info("Unified content: " + content.scenes().sceneCount() + " maps, "
                + content.items().entries().size() + " items");
        content.resources()
                .forEach((name, resource) ->
                        log.debug("Content " + name + ": " + resource.pack() + " / " + resource.path()));
        InetAddress address = InetAddress.getByName(settings.bind());
        try (ServerSocket listener = new ServerSocket()) {
            Path keys = dataDirectory.resolve("keys");
            boolean generate = !Files.exists(keys.resolve("private.pk8"));
            log.info(generate ? "Generating server keypair" : "Loading server keypair");
            PrivateKey key = HandshakeKeys.loadOrCreate(keys);
            if (generate)
                log.info("Public key : "
                        + Files.readString(keys.resolve("public.txt")).trim());
            // The console/WebUI and the game share this single account store and writer path.
            {
                log.debug(
                        "Resources and database initialization elapsed-ms=" + ((System.nanoTime() - startup) / 1000000)
                                + "; weapons=" + scenes.weapons().weapons().size());
                accounts.observeDatabase((operation, millis, failed) -> {
                    if (failed)
                        log.warn("Database operation failed; operation=" + operation + "; duration-ms=" + millis);
                    else if (millis >= 100)
                        log.debug("Slow database operation; operation=" + operation + "; duration-ms=" + millis);
                });
                accounts.watchSessions();
                log.info("Database: " + accounts.database().describe() + "; schema="
                        + org.tortodrone.storage.Database.SCHEMA_VERSION);
                log.info("Loaded " + scenes.catalog().sceneCount() + " maps, "
                        + catalog.entries().size() + " items, "
                        + accounts.list().size() + " accounts");
                listener.bind(new InetSocketAddress(address, settings.port()));
                log.debug("Public key: " + keys.resolve("public.txt"));
                log.debug("Account database: " + accounts.database().describe());
                DatagramEndpoint bound;
                try {
                    bound = DatagramEndpoint.bind(address, listener.getLocalPort(), message -> log.warn(message));
                } catch (IOException unavailable) {
                    bound = null;
                    log.warn("UDP datagram transport unavailable; scene updates stay on TCP: "
                            + unavailable.getMessage());
                }
                final DatagramEndpoint datagrams = bound;
                control.resources(scenes, catalog.entries().size());
                try (datagrams) {
                    accept(
                            listener,
                            key,
                            log,
                            accounts,
                            settings.maxClients(),
                            settings.welcomeMessage(),
                            settings.loginFocusIcon(),
                            control,
                            console,
                            startup,
                            webReady,
                            setupNotice,
                            datagrams);
                }
            }
        }
    }

    private static void accept(
            ServerSocket listener,
            PrivateKey key,
            ServerLog log,
            AccountStore accounts,
            int maxClients,
            String welcomeMessage,
            String loginFocusIcon,
            ServerControl control,
            ServerConsole console,
            long startup,
            Runnable webReady,
            Runnable setupNotice,
            DatagramEndpoint datagrams)
            throws IOException {
        ClientConnections clients = new ClientConnections();
        Semaphore slots = new Semaphore(maxClients);
        control.listening(listener, console);
        if (listener.isClosed()) {
            log.info("Server stopped; startup cancelled.");
            return;
        }
        Thread shutdown = new Thread(
                () -> {
                    console.close();
                    try {
                        listener.close();
                    } catch (IOException ignored) {
                    }
                    clients.close();
                    // Stop scene lanes after sessions stop, then close storage before the
                    // logger. AccountStore.close is idempotent, so the normal path's close later is a no-op.
                    org.tortodrone.world.SceneScheduler.shared().close();
                    accounts.close();
                    // Joins must finish before taking the log monitor used by handlers.
                    synchronized (log) {
                        log.info("Server stopped.");
                        log.close();
                    }
                },
                "ServerShutdown");
        Runtime.getRuntime().addShutdownHook(shutdown);
        try (var expiry = new AuctionExpiry(accounts.auctions(), log);
                var inventoryExpiry = new InventoryExpirySweeper(accounts, log)) {
            log.debug("Limits: " + maxClients
                    + " clients; 64 KiB upstream / 1 MiB downstream frame; 15 s handshake / 60 s session idle timeout");
            log.info("Done! Listening on " + listener.getInetAddress().getHostAddress() + ":" + listener.getLocalPort()
                    + (datagrams == null ? " (TCP)" : " (TCP/UDP)"));
            webReady.run();
            log.info("Server ready ("
                    + String.format(java.util.Locale.ROOT, "%.3fs", (System.nanoTime() - startup) / 1e9) + ")");
            log.info("Type help for server commands.");
            setupNotice.run();
            while (!listener.isClosed()) {
                Socket client;
                try {
                    client = listener.accept();
                } catch (IOException e) {
                    if (listener.isClosed()) break;
                    throw e;
                }
                if (!slots.tryAcquire()) {
                    client.close();
                    log.warn("Connection limit reached");
                    continue;
                }
                long id = control.nextSessionId();
                control.connection(id, client);
                clients.start(client, "Client-" + id, () -> {
                    try {
                        receive(
                                client,
                                id,
                                key,
                                listener.getLocalPort(),
                                log,
                                accounts,
                                control.sessions(),
                                welcomeMessage,
                                loginFocusIcon,
                                datagrams);
                    } finally {
                        control.disconnected(id);
                        slots.release();
                    }
                });
            }
        } finally {
            clients.close();
            try {
                Runtime.getRuntime().removeShutdownHook(shutdown);
                log.info("Server stopped.");
            } catch (IllegalStateException shuttingDown) {
                // Keep main's account/log/lock cleanup behind the hook's final message.
                ClientConnections.await(shutdown);
            }
        }
    }

    private static void hostDiagnostics(ServerLog log) {
        var metrics = RuntimeMetrics.capture();
        log.info("OS: " + System.getProperty("os.name") + " (" + System.getProperty("os.arch") + ")");
        log.info("Java: " + System.getProperty("java.runtime.version") + " / " + System.getProperty("java.vendor"));
        log.info("CPU: " + metrics.processors() + " logical processors");
        log.info("Heap: " + RuntimeMetrics.mib(metrics.heapUsed()) + " / " + RuntimeMetrics.mib(metrics.heapMax())
                + " MiB");
        log.debug("Host: os-version=" + System.getProperty("os.version") + "; physical-total=" + metrics.physicalTotal()
                + "; physical-free=" + metrics.physicalFree() + "; process-uptime-ms=" + metrics.processUptime()
                + "; process-cpu=" + metrics.processCpu());
    }

    private static void receive(
            Socket client,
            long id,
            PrivateKey key,
            int port,
            ServerLog log,
            AccountStore accounts,
            SessionRegistry sessions,
            String welcomeMessage,
            String loginFocusIcon,
            DatagramEndpoint datagrams) {
        long connected = System.nanoTime();
        String reason = "remote closed";
        sessions.connected(id, client.getRemoteSocketAddress());
        log.info("Connected | session=" + id + " | endpoint=" + client.getRemoteSocketAddress());
        log.debug("Client connected from " + client.getRemoteSocketAddress());
        try (client) {
            // Small movement/acknowledgement frames must not wait for a delayed TCP ACK.
            client.setTcpNoDelay(true);
            client.setSoTimeout(15000);
            SessionLog sessionLog = sessions.observe(id, new SessionLog() {
                @Override
                public boolean debugEnabled() {
                    return log.debugEnabled();
                }

                @Override
                public void debug(String message) {
                    log.debug(message + " | session=" + id);
                }

                @Override
                public void info(String message) {
                    log.info(message + " | session=" + id);
                }

                @Override
                public void warn(String message) {
                    log.warn(message + " | session=" + id);
                }
            });
            // A wildcard listener uses the concrete local interface of this connection.
            SecureHandshake.run(
                    client,
                    key,
                    sessionLog,
                    true,
                    Math.toIntExact(id),
                    client.getLocalAddress().getHostAddress(),
                    port,
                    accounts,
                    welcomeMessage,
                    loginFocusIcon,
                    datagrams);
        } catch (SocketTimeoutException e) {
            reason = "idle timeout";
            log.debug("Client idle timeout | session=" + id);
        } catch (java.security.GeneralSecurityException e) {
            reason = "secure exchange rejected";
            log.warn("Secure exchange failed; check the launcher's public key");
        } catch (IOException e) {
            boolean closed = client.isClosed();
            reason = closed ? "server closed or session invalidated" : "protocol/I/O rejected";
            log.debug("Protocol/I/O rejected: "
                    + (e instanceof org.tortodrone.protocol.SessionDecoder.Rejected
                            ? e.getMessage()
                            : e.getClass().getSimpleName() + (closed ? "" : ServerLog.frames(e))));
        } catch (Exception e) {
            // The session loop outlives the handshake, so an unhandled bug here can surface
            // minutes after login. Keep the frame list: the class name alone has no origin.
            reason = "session failed";
            log.warn("Session failed: " + e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : ": " + e.getMessage()) + ServerLog.frames(e));
        } finally {
            var identity = sessions.find(id);
            log.info("Disconnected | session=" + id + " | account="
                    + (identity == null || identity.accountId() == null
                            ? "unverified"
                            : identity.username() + " (#" + identity.accountId() + ")")
                    + " | duration=" + ((System.nanoTime() - connected) / 1000000000) + "s | reason=" + reason);
            sessions.disconnected(id);
            log.debug("Client disconnected | session=" + id);
        }
    }
}
