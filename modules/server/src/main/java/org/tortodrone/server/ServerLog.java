package org.tortodrone.server;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** Bounded UTF-8 operational logs and structured subscriptions; no authentication payloads. */
public final class ServerLog implements AutoCloseable {
    public record Event(Instant timestamp, String level, String thread, String message, String line) {}
    /** Local date and time (day-month-year) for terse, human-readable log prefixes. */
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss");

    private static final String RESET = "\u001b[0m";
    private static final String DIM = "\u001b[2m";
    private static final String BOLD = "\u001b[1m";
    private static final String CYAN = "\u001b[36m";
    private static final String BRIGHT_CYAN = "\u001b[96m";
    private static final String BRIGHT_GREEN = "\u001b[92m";
    private static final String BRIGHT_YELLOW = "\u001b[93m";
    private static final String BRIGHT_RED = "\u001b[91m";
    private static final String BRIGHT_WHITE = "\u001b[97m";
    private static final String GRAY = "\u001b[90m";

    private final Path directory;
    private final boolean colorConsole;
    private final CopyOnWriteArrayList<Consumer<Event>> observers = new CopyOnWriteArrayList<>();
    private PrintWriter file;
    private long bytes;
    private long maxBytes = 10L * 1024 * 1024;
    private int retention = 5;
    private boolean debugEnabled, closed;
    private Consumer<String> consoleOutput;
    private volatile Event recentFailure;

    synchronized void setConsoleOutput(Consumer<String> output) {
        consoleOutput = output;
    }
    /** Local-only startup banner lines bypass log files and WebUI observers. */
    synchronized void banner(String text) {
        if (colorConsole) emit("");
        for (String line : text.split("\\R", -1)) {
            if (consoleOutput == null) System.out.println(colorConsole ? BOLD + BRIGHT_CYAN + line + RESET : line);
            else consoleOutput.accept(colorConsole ? BOLD + BRIGHT_CYAN + line + RESET : line);
        }
        if (colorConsole) emit("");
    }

    /** Interactive-console section label; never written to logs or observers. */
    synchronized void section(String title) {
        if (!colorConsole) return;
        emit("");
        emit("  " + DIM + "── " + RESET + BOLD + BRIGHT_CYAN + safe(title) + RESET + DIM + " ──" + RESET);
    }

    /** Local-only setup notices bypass log files and WebUI observers. */
    synchronized void localNotice(String message) {
        message = safe(message);
        String line = colorConsole
                ? "  " + BOLD + BRIGHT_YELLOW + message + RESET
                : format(LocalDateTime.now(), "INFO", Thread.currentThread().getName(), message);
        if (consoleOutput == null) System.out.println(line);
        else consoleOutput.accept(line);
    }

    private void emit(String line) {
        if (consoleOutput == null) System.out.println(line);
        else consoleOutput.accept(line);
    }

    private static boolean detectColorConsole() {
        Console console = System.console();
        if (console == null || !console.isTerminal() || System.getenv("NO_COLOR") != null) return false;
        String term = System.getenv("TERM");
        if ("dumb".equalsIgnoreCase(term)) return false;
        if ((term == null || term.isBlank())
                && System.getenv("WT_SESSION") == null
                && System.getenv("COLORTERM") == null) return false;
        return true;
    }

    public AutoCloseable subscribe(Consumer<Event> observer) {
        observers.add(observer);
        return () -> observers.remove(observer);
    }

    public Event recentFailure() {
        return recentFailure;
    }

    public Path directory() {
        return directory;
    }

    public ServerLog(Path directory) throws IOException {
        this(directory, detectColorConsole());
    }

    ServerLog(Path directory, boolean colorConsole) throws IOException {
        this.directory = directory;
        this.colorConsole = colorConsole;
        Files.createDirectories(directory);
        if (Files.getFileStore(directory).supportsFileAttributeView("posix"))
            Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString("rwx------"));
        open();
    }

    private void open() throws IOException {
        Path path = directory.resolve("latest.log");
        file = new PrintWriter(
                Files.newBufferedWriter(
                        path, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND),
                true);
        if (Files.getFileStore(path).supportsFileAttributeView("posix"))
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"));
        bytes = Files.size(path);
    }

    synchronized void configure(long maxBytes, int retention) throws IOException {
        if (maxBytes < 1024 || retention < 1 || retention > 100)
            throw new IllegalArgumentException("Invalid log rotation settings");
        this.maxBytes = maxBytes;
        this.retention = retention;
        try (var paths = Files.newDirectoryStream(directory, "server-*.log")) {
            for (Path path : paths) {
                var match = java.util.regex.Pattern.compile("server-([0-9]+)\\.log")
                        .matcher(path.getFileName().toString());
                if (match.matches())
                    try {
                        if (Long.parseLong(match.group(1)) > retention) Files.delete(path);
                    } catch (NumberFormatException ignored) {
                    }
            }
        }
    }

    synchronized void setDebugEnabled(boolean enabled) {
        debugEnabled = enabled;
    }

    public synchronized boolean debugEnabled() {
        return debugEnabled;
    }

    void info(String message) {
        write("INFO", message, false);
    }

    /** Infra startup step: normal file event, compact styled line on interactive terminals. */
    void startup(String message) {
        write("INFO", message, true);
    }

    void warn(String message) {
        write("WARN", message, false);
    }

    void error(String message) {
        write("ERROR", message, false);
    }

    synchronized void debug(String message) {
        if (debugEnabled) write("DEBUG", message, false);
    }

    private synchronized void write(String level, String message, boolean startup) {
        if (closed) return;
        message = safe(message);
        var timestamp = Instant.now();
        var now = LocalDateTime.now();
        String thread = Thread.currentThread().getName();
        String line = format(now, level, thread, message);
        var event = new Event(timestamp, level, thread, message, line);
        if (level.equals("WARN") || level.equals("ERROR")) recentFailure = event;
        String consoleLine = consoleLine(level, thread, message, line, now, startup);
        if (consoleOutput == null) System.out.println(consoleLine);
        else consoleOutput.accept(consoleLine);
        int length = line.getBytes(StandardCharsets.UTF_8).length
                + System.lineSeparator().getBytes(StandardCharsets.UTF_8).length;
        try {
            if (bytes > 0 && bytes + length > maxBytes) rotate();
            file.println(line);
            bytes += length;
            if (file.checkError()) startupError("Could not write the server log");
        } catch (IOException failure) {
            startupError(
                    "Could not rotate the server log: " + failure.getClass().getSimpleName());
        }
        // Observers must enqueue quickly. UI implementations consume bounded queues on the EDT.
        for (var observer : observers)
            try {
                observer.accept(event);
            } catch (RuntimeException ignored) {
                /* Observation cannot break gameplay. */
            }
    }

    private void rotate() throws IOException {
        file.close();
        try {
            Files.deleteIfExists(directory.resolve("server-" + retention + ".log"));
            for (int n = retention - 1; n >= 1; n--) {
                Path from = directory.resolve("server-" + n + ".log");
                if (Files.exists(from))
                    Files.move(
                            from, directory.resolve("server-" + (n + 1) + ".log"), StandardCopyOption.REPLACE_EXISTING);
            }
            Files.move(
                    directory.resolve("latest.log"),
                    directory.resolve("server-1.log"),
                    StandardCopyOption.REPLACE_EXISTING);
        } finally {
            open();
        }
    }

    static void startupError(String message) {
        System.err.println(
                format(LocalDateTime.now(), "ERROR", Thread.currentThread().getName(), safe(message)));
    }

    private static String safe(String message) {
        message = String.valueOf(message).replace('\r', ' ').replace('\n', ' ').replace('\u001b', ' ');
        return message.length() > 8192 ? message.substring(0, 8192) + " [truncated]" : message;
    }

    private static String format(LocalDateTime timestamp, String level, String thread, String message) {
        return "[" + timestamp.format(TIME) + "] [" + thread + "/" + level + "]: " + message;
    }

    private String consoleLine(
            String level, String thread, String message, String plain, LocalDateTime timestamp, boolean startup) {
        if (!colorConsole) return plain;
        if (startup) return "  " + styleStartup(level, message) + RESET;
        String levelColor = switch (level) {
            case "DEBUG" -> GRAY;
            case "WARN" -> BRIGHT_YELLOW;
            case "ERROR" -> BRIGHT_RED;
            default -> CYAN;
        };
        return DIM + "[" + timestamp.format(TIME) + "] [" + thread + "/" + RESET + levelColor + level + RESET + DIM
                + "]: " + RESET + message;
    }

    private static String styleStartup(String level, String message) {
        if (level.equals("WARN")) return BRIGHT_YELLOW + message;
        if (level.equals("ERROR")) return BRIGHT_RED + message;
        if (message.startsWith("Starting Tortodrone server version ")) return BOLD + BRIGHT_WHITE + message;
        if (message.startsWith("Done! Listening on ") || message.startsWith("Server ready ("))
            return BOLD + BRIGHT_GREEN + message;
        if (message.startsWith("WebUI Ready ")) return BOLD + BRIGHT_CYAN + message;
        if (message.startsWith("Type help for server commands.")) return GRAY + message;
        if (message.startsWith("Generating server keypair") || message.startsWith("Loading server keypair"))
            return CYAN + message;
        int colon = message.indexOf(": ");
        if (colon > 0 && colon <= 24) {
            String label = message.substring(0, colon + 1);
            if (label.matches("[A-Za-z][A-Za-z /-]*:"))
                return BOLD + CYAN + label + RESET + " " + message.substring(colon + 2);
        }
        return message;
    }

    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true;
        file.close();
        observers.clear();
    }
}
