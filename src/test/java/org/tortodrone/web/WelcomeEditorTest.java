package org.tortodrone.web;

import static org.tortodrone.support.TestWire.check;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import org.tortodrone.core.ContentFiles;
import org.tortodrone.core.config.ServerSettings;

/** Only the welcome notice settings are replaced, preserving the rest of the active settings file. */
public final class WelcomeEditorTest {
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("tortodrone-welcome-editor-");
        try {
            Path legacy = root.resolve("data/server.properties");
            Files.createDirectories(legacy.getParent());
            Files.writeString(legacy, "# legacy fixture\nserver-port=0\nwebui-enabled=false\n");
            var editor = new WelcomeEditor(legacy);
            var initial = editor.read();
            check(
                    initial.get("message").equals(ServerSettings.DEFAULT_WELCOME_MESSAGE)
                            && initial.get("icon").equals(ServerSettings.DEFAULT_LOGIN_FOCUS_ICON),
                    "missing keys fall back to the bundled welcome notice and stock icon");
            String message = "Line #1 = 100% \\ ready — café ☃";
            var saved = editor.save(message, "ui/minimap/objective.png", (String) initial.get("revision"));
            check(
                    saved.get("message").equals(message)
                            && saved.get("icon").equals("ui/minimap/objective.png")
                            && ServerSettings.read(legacy).welcomeMessage().equals(message)
                            && ServerSettings.read(legacy).loginFocusIcon().equals("ui/minimap/objective.png"),
                    "properties escape literals exactly and keep the chosen icon");
            check(
                    Files.readString(legacy).contains("# legacy fixture")
                            && Files.readString(legacy).contains("server-port=0"),
                    "legacy comments and settings are preserved");
            // A message-only save keeps the icon already written beside it.
            var messageOnly = editor.save("Second", (String) saved.get("revision"));
            check(
                    messageOnly.get("icon").equals("ui/minimap/objective.png"),
                    "editing the chat message alone preserves the icon");
            refused(() -> editor.save("Other", (String) saved.get("revision")));
            check(ServerSettings.read(legacy).welcomeMessage().equals("Second"), "stale updates are refused");
            refused(() -> editor.save("Third", "ui/not-a-stock-icon.png", ContentFiles.digest(legacy)));
            check(
                    ServerSettings.read(legacy).loginFocusIcon().equals("ui/minimap/objective.png"),
                    "unknown artwork is refused");
            editor.save("Second", "", ContentFiles.digest(legacy));
            check(ServerSettings.read(legacy).loginFocusIcon().isEmpty(), "an empty icon hides the slot");

            Path yaml = root.resolve("config/server.yml");
            var missing = new WelcomeEditor(yaml);
            var absent = missing.read();
            check(
                    absent.get("message").equals(ServerSettings.DEFAULT_WELCOME_MESSAGE)
                            && absent.get("icon").equals(ServerSettings.DEFAULT_LOGIN_FOCUS_ICON)
                            && absent.get("revision").equals("absent")
                            && !Files.exists(yaml),
                    "missing configuration is not created by a read");
            missing.save("Welcome!", (String) absent.get("revision"));
            String configured = Files.readString(yaml);
            check(
                    ServerSettings.read(yaml).welcomeMessage().equals("Welcome!")
                            && ServerSettings.read(yaml)
                                    .loginFocusIcon()
                                    .equals(ServerSettings.DEFAULT_LOGIN_FOCUS_ICON)
                            && configured.contains("welcome-message: 'Welcome!'")
                            && configured.contains("login-focus-icon: 'ui/minimap/newconversation.png'")
                            && configured.contains("# Folder name under content/maps"),
                    "creating settings keeps bundled comments and quotes both values");
            System.out.println(
                    "PASS: welcome editor preserves settings files, escapes properties, rejects stale/unknown"
                            + " values and creates safe defaults");
        } finally {
            try (var paths = Files.walk(root)) {
                for (var path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }

    private static void refused(Action action) throws Exception {
        try {
            action.run();
            throw new AssertionError("Stale welcome update accepted");
        } catch (IOException expected) {
        }
    }

    @FunctionalInterface
    private interface Action {
        void run() throws Exception;
    }
}
