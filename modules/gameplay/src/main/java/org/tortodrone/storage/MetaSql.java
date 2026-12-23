package org.tortodrone.storage;

/**
 * Numeric helpers for the shared {@code metadata} key/value table.
 *
 * <p>{@code metadata.value} is text, so a bare {@code value::bigint} can reach an unrelated row:
 * PostgreSQL may push a qualifier down to the table scan, before the key filter that proves the
 * row is numeric. The guarded form keeps that cast local to rows that really hold a number.
 */
final class MetaSql {
    private MetaSql() {}

    /** A {@code bigint} expression for a numeric metadata text column, null for any other value. */
    static String longValue(String column) {
        return "CASE WHEN " + column + " ~ '^-?[0-9]{1,18}$' THEN " + column + "::bigint END";
    }
}
