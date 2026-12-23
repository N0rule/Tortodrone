package org.tortodrone.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.tortodrone.core.ContentFiles;
import org.tortodrone.core.config.ServerSettings;

/** Only the welcome notice lines (chat message and Uplink row icon) of the active settings file
 *  can be replaced. */
final class WelcomeEditor {
    private final Path file;

    WelcomeEditor(Path file) {
        this.file = file.toAbsolutePath().normalize();
    }

    private String revision() throws IOException {
        return Files.exists(file) ? ContentFiles.digest(file) : "absent";
    }

    synchronized Map<String, Object> read() throws IOException {
        var settings = Files.exists(file) ? ServerSettings.read(file) : null;
        return Map.of(
                "message",
                settings == null ? ServerSettings.DEFAULT_WELCOME_MESSAGE : settings.welcomeMessage(),
                "icon",
                settings == null ? ServerSettings.DEFAULT_LOGIN_FOCUS_ICON : settings.loginFocusIcon(),
                "revision",
                revision());
    }

    /** Keep the configured icon when a caller only edits the chat message. */
    synchronized Map<String, Object> save(String value, String expected) throws IOException {
        return save(value, null, expected);
    }

    synchronized Map<String, Object> save(String value, String icon, String expected) throws IOException {
        String message = ServerSettings.welcomeMessage(value);
        String chosen = icon != null
                ? ServerSettings.loginFocusIcon(icon)
                : Files.exists(file)
                        ? ServerSettings.read(file).loginFocusIcon()
                        : ServerSettings.DEFAULT_LOGIN_FOCUS_ICON;
        if (!expected.equals(revision())) throw new IOException("Server settings changed; refresh before saving");
        boolean existed = Files.exists(file);
        if (!existed) ServerSettings.load(file);
        boolean yaml = file.toString().endsWith(".yml");
        String updated = update(Files.readString(file), yaml, message, chosen);
        Path parent = file.getParent(),
                candidate = Files.createTempFile(parent, ".welcome-", yaml ? ".yml" : ".properties");
        try {
            Files.writeString(candidate, updated, StandardCharsets.UTF_8);
            ServerSettings.read(candidate);
            if (existed && !expected.equals(revision()))
                throw new IOException("Server settings changed; refresh before saving");
            Files.move(candidate, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(candidate);
        }
        return read();
    }

    private static String update(String text, boolean yaml, String message, String icon) {
        String updated = replace(
                text,
                yaml,
                "welcome-message",
                yaml ? yaml(message) : properties(message),
                "# Shown once in chat after a knight enters the world. Set to \"\" to disable.");
        return replace(
                updated,
                yaml,
                "login-focus-icon",
                yaml ? yaml(icon) : properties(icon),
                "# Icon beside the Uplink \"For You Today\" row; empty hides it. One of: "
                        + String.join(", ", ServerSettings.LOGIN_FOCUS_ICONS));
    }

    /** Replace one scalar setting, collapsing an edited YAML block scalar and appending when absent. */
    private static String replace(String text, boolean yaml, String key, String value, String comment) {
        String newline = text.contains("\r\n") ? "\r\n" : "\n";
        var lines = new ArrayList<>(Arrays.asList(text.split("\r?\n", -1)));
        int found = -1;
        String pattern = "^" + key + "[ \\t]*[:=].*";
        for (int i = 0; i < lines.size(); i++)
            if (lines.get(i).matches(pattern)) {
                found = i;
                break;
            }
        String line = key + (yaml ? ": " : "=") + value;
        if (found < 0) {
            if (!lines.isEmpty() && lines.getLast().isEmpty()) lines.removeLast();
            lines.add(comment);
            lines.add(line);
            if (text.isEmpty() || text.endsWith(newline)) lines.add("");
        } else {
            if (yaml) {
                String current = lines.get(found)
                        .substring(lines.get(found).indexOf(':') + 1)
                        .strip();
                if ((current.startsWith("|") || current.startsWith(">"))
                        && !current.startsWith("'")
                        && !current.startsWith("\"")) {
                    int end = found + 1;
                    while (end < lines.size()
                            && (lines.get(end).isBlank()
                                    || Character.isWhitespace(lines.get(end).charAt(0)))) end++;
                    lines.subList(found + 1, end).clear();
                }
            }
            lines.set(found, line);
        }
        return String.join(newline, lines);
    }

    /** YAML single-quoted scalar: only the quote itself needs doubling. */
    private static String yaml(String value) {
        return "'" + value.replace("'", "''") + "'";
    }

    /** Properties values escape literals and non-ASCII so Java's ISO-8859-1 loader round-trips them. */
    private static String properties(String value) {
        var out = new StringBuilder(value.length() + 8);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < ' ' || c > 0x7e) out.append(String.format("\\u%04x", (int) c));
            else {
                if (c == '\\' || c == '=' || c == ':' || c == '#' || c == '!') out.append('\\');
                out.append(c);
            }
        }
        return out.toString();
    }
}
