package org.tortodrone.server;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.Files;
import java.nio.file.Path;
import org.tortodrone.account.Passwords;
import org.tortodrone.storage.Database;

/** A deployment without a database server still gets PostgreSQL and keeps its rows. */
public final class LocalPostgresTest {
    private LocalPostgresTest() {}

    public static void main(String[] args) throws Exception {
        Path home = Files.createTempDirectory("tortodrone-local-postgres-");
        String schema = "td_local_probe";
        try (var local = LocalPostgres.start(home, schema, 4)) {
            check(local.port() > 0, "bundled PostgreSQL listens on a free loopback port");
            check(
                    Files.isDirectory(home.resolve("postgres").resolve("cluster")),
                    "the cluster lives under data/postgres");
            check(local.config().schema().equals(schema), "the configured schema is kept");
            try (var database = new Database(local.config(), true)) {
                check(
                        database.create("Alice", new Passwords.Protection(new byte[16], new byte[32]), false) > 0,
                        "an account is persisted in the bundled database");
            }
        }
        // A process killed between starts leaves a postmaster lock that must not block restart.
        Files.writeString(
                home.resolve("postgres/cluster/postmaster.pid"),
                Integer.MAX_VALUE + "\n" + home + "\n0\n5432\n/tmp\n127.0.0.1\n0\n");
        try (var local = LocalPostgres.start(home, schema, 4);
                var database = new Database(local.config(), true)) {
            check(
                    database.list().stream()
                            .anyMatch(account -> account.username().equals("Alice")),
                    "rows survive a restart and a stale postmaster lock");
        }
    }
}
