package org.tortodrone.server;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.*;
import java.util.*;

public final class ServerLogTest {
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("tortodrone-log-");
        try {
            Path interactive = Files.createTempDirectory("tortodrone-log-color-");
            try (var log = new ServerLog(interactive, true)) {
                var lines = new ArrayList<String>();
                log.setConsoleOutput(lines::add);
                log.banner("  banner\n / line");
                log.section("System");
                log.startup("OS: Linux (amd64)");
                log.info("Connected | session=1");
                log.localNotice("WebUI first-run setup code: 12345678");
                check(
                        lines.get(0).isEmpty()
                                && lines.get(1).contains("\u001b[")
                                && lines.get(1).contains("banner")
                                && lines.get(2).contains(" / line")
                                && lines.get(3).isEmpty()
                                && lines.get(5).contains("System")
                                && lines.get(6).startsWith("  ")
                                && lines.get(6).contains("OS:")
                                && lines.get(6).contains("Linux (amd64)")
                                && lines.get(6).contains("\u001b["),
                        "interactive console styles banner, section and startup labels");
                check(
                        lines.get(7).contains("Connected | session=1")
                                && lines.get(7).contains("\u001b["),
                        "interactive runtime log keeps timestamp styling beside operation");
                check(
                        lines.get(8).contains("WebUI first-run setup code: 12345678")
                                && !lines.get(8).matches("(?s).*\\[\\d{2}-\\d{2}-\\d{4}.*"),
                        "interactive private notice stays local and compact");
                String persisted = Files.readString(interactive.resolve("latest.log"));
                check(
                        persisted.contains("/INFO]: OS: Linux (amd64)")
                                && persisted.contains("/INFO]: Connected | session=1")
                                && !persisted.contains("\u001b[")
                                && !persisted.contains("banner")
                                && !persisted.contains("System")
                                && !persisted.contains("12345678"),
                        "interactive presentation stays out of persisted logs");
            } finally {
                Files.deleteIfExists(interactive.resolve("latest.log"));
                Files.deleteIfExists(interactive);
            }
            try (var log = new ServerLog(root)) {
                log.setConsoleOutput(line -> {});
                log.configure(1024, 2);
                var observed = new ArrayList<ServerLog.Event>();
                try (var subscription = log.subscribe(observed::add)) {
                    var local = new ArrayList<String>();
                    log.setConsoleOutput(local::add);
                    log.banner("  banner\n / line");
                    check(
                            local.equals(List.of("  banner", " / line"))
                                    && observed.isEmpty()
                                    && !Files.readString(root.resolve("latest.log"))
                                            .contains("banner"),
                            "startup banner is raw console-only output");
                    local.clear();
                    log.localNotice("Private setup notice");
                    check(
                            local.size() == 1
                                    && local.getFirst().matches("\\[.*\\] \\[.*?/INFO\\]: Private setup notice")
                                    && observed.isEmpty()
                                    && !Files.readString(root.resolve("latest.log"))
                                            .contains("Private setup notice"),
                            "private notices use standard console formatting without persistence or remote observers");
                    check(
                            local.getFirst()
                                    .matches(
                                            "\\[\\d{2}-\\d{2}-\\d{4} \\d{2}:\\d{2}:\\d{2}\\] \\[.*?/INFO\\]: Private setup notice"),
                            "console prefix is day-month-year local time");
                    log.info("Normal 雪");
                    log.debug("hidden diagnostic");
                    check(observed.size() == 1, "normal suppresses debug for file and observers");
                    log.setDebugEnabled(true);
                    log.debug("debug diagnostic");
                    log.warn("one\ntwo\rthree");
                    check(
                            observed.get(1).level().equals("DEBUG")
                                    && observed.get(2).message().equals("one two three"),
                            "typed severity and newline sanitization");
                    for (int n = 0; n < 100; n++) log.info("Rotating line " + n + " " + "x".repeat(100));
                }
                Files.writeString(root.resolve("server-99.log"), "old rotation");
                Files.writeString(root.resolve("server-owner.log"), "unrelated");
                log.configure(1024, 2);
                check(
                        !Files.exists(root.resolve("server-99.log")) && Files.exists(root.resolve("server-owner.log")),
                        "reduced retention removes only owned numbered rotations");
                Files.delete(root.resolve("server-owner.log"));
                check(log.recentFailure().level().equals("WARN"), "significant failures exposed structurally");
            }
            try (var files = Files.list(root)) {
                check(files.count() == 3, "bounded rotation retention");
            }
            check(
                    Files.readString(root.resolve("latest.log")).contains("Rotating line 99"),
                    "latest persisted UTF-8 log remains writable after rotation");
            for (int n = 1; n <= 2; n++)
                check(Files.size(root.resolve("server-" + n + ".log")) <= 1024, "rotated file size bounded");
            System.out.println(
                    "PASS: normal/debug structured events, sanitization, UTF-8, significant failures and bounded log rotation");
        } finally {
            try (var files = Files.walk(root)) {
                for (var file : files.sorted(Comparator.reverseOrder()).toList()) Files.delete(file);
            }
        }
    }
}
