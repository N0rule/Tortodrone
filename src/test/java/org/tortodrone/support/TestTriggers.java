package org.tortodrone.support;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.regex.Pattern;

/**
 * Injected failure triggers for standalone tests.
 *
 * <p>Fixtures are written as the compact SQLite form the tests used to execute; this translates
 * it to a PostgreSQL trigger function so the same rollback paths stay exercised.
 */
public final class TestTriggers {
    private static final Pattern GLOB = Pattern.compile("([A-Za-z_][A-Za-z0-9_.]*)\\s+GLOB\\s+'([^']*)'");
    private static final String PREFIX = "CREATE TRIGGER ";

    private TestTriggers() {}

    /** Create the trigger described by {@code CREATE TRIGGER … BEGIN SELECT RAISE(ABORT,'…'); END}. */
    public static void create(Connection c, String sqlite) throws SQLException {
        String text = sqlite.strip();
        if (!text.startsWith(PREFIX)) throw new IllegalArgumentException("Not a trigger: " + sqlite);
        String rest = text.substring(PREFIX.length());
        int split = rest.indexOf(' ');
        if (split < 0) throw new IllegalArgumentException("Missing trigger event: " + sqlite);
        String name = rest.substring(0, split);
        rest = rest.substring(split + 1).strip();

        int body = rest.indexOf("BEGIN");
        if (body < 0) throw new IllegalArgumentException("Missing trigger body: " + sqlite);
        String head = rest.substring(0, body).strip();
        String message = message(rest.substring(body));

        String condition = null;
        int when = head.indexOf(" WHEN ");
        if (when >= 0) {
            condition = head.substring(when + " WHEN ".length()).strip();
            head = head.substring(0, when).strip();
        }
        int on = head.indexOf(" ON ");
        if (on < 0) throw new IllegalArgumentException("Missing trigger table: " + sqlite);
        String event = head.substring(0, on).strip();
        String table = head.substring(on + " ON ".length()).strip();

        try (var s = c.createStatement()) {
            s.execute("CREATE FUNCTION " + name + "() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION '"
                    + message.replace("'", "''") + "'; END $$");
            s.execute("CREATE TRIGGER " + name + " " + event + " ON " + table + " FOR EACH ROW"
                    + (condition == null ? "" : " WHEN (" + condition(condition) + ")")
                    + " EXECUTE FUNCTION " + name + "()");
        }
    }

    /** Remove a trigger created by {@link #create}; dependent triggers go with its function. */
    public static void drop(Connection c, String name) throws SQLException {
        try (var s = c.createStatement()) {
            s.execute("DROP FUNCTION IF EXISTS " + name + "() CASCADE");
        }
    }

    private static String message(String body) {
        String marker = "RAISE(ABORT,'";
        int start = body.indexOf(marker);
        if (start < 0) throw new IllegalArgumentException("Missing RAISE(ABORT) message: " + body);
        start += marker.length();
        int end = body.indexOf("')", start);
        if (end < 0) throw new IllegalArgumentException("Unterminated RAISE(ABORT) message: " + body);
        return body.substring(start, end);
    }

    /** SQLite GLOB uses {@code *}/{@code ?}; PostgreSQL LIKE uses {@code %}/{@code _}. */
    private static String condition(String condition) {
        var matcher = GLOB.matcher(condition);
        var converted = new StringBuffer();
        while (matcher.find()) {
            String pattern = matcher.group(2).replace("*", "%").replace("?", "_");
            matcher.appendReplacement(converted, matcher.group(1) + " LIKE '" + pattern + "'");
        }
        matcher.appendTail(converted);
        return converted.toString();
    }
}
