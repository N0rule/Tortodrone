package org.tortodrone.server;

import static org.tortodrone.support.TestWire.check;

/** A startup error shows the cause a wrapper message would otherwise hide. */
public final class StartupFailureMessageTest {
    private StartupFailureMessageTest() {}

    public static void main(String[] args) {
        var refused = new java.io.IOException(
                "PostgreSQL storage unavailable; check storage-url, credentials and that the server is running",
                new java.sql.SQLException("Connection refused"));
        check(
                Server.startupFailure(refused)
                        .equals("Server startup failed: PostgreSQL storage unavailable; check storage-url, "
                                + "credentials and that the server is running (Connection refused)"),
                "the driver cause is appended to the startup error");
        check(
                Server.startupFailure(new IllegalStateException()).contains("IllegalStateException"),
                "an unnamed failure still names its type");
        check(
                !Server.startupFailure(new java.io.IOException("same", new java.io.IOException("same")))
                        .contains("(same)"),
                "a cause already present in the message is not repeated");
    }
}
