package org.owcord.runtime;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Storage contract for immutable daily records. Keys are slash-separated validated
 * ASCII identifiers ending in an ISO date. Implementations must atomically insert
 * only when absent and return the persisted winning value on conflicts.
 */
public interface DailyRewardStorage extends AutoCloseable {
    record Reservation(boolean inserted, String json) {}
    Reservation reserve(String key, String json);
    /** Null denotes exhausted stock; existing daily claims still win over exhaustion. */
    default Reservation reserveLimited(String key, String json, String prefix, String reward, int limit) {
        throw new UnsupportedOperationException("Limited stock requires SQLite storage");
    }
    /** Atomically award one remaining unit to a past participant after the inclusive deadline.
     * Null means no stock or no eligible participant. Bonus records share the ordinary stock scope. */
    default String settleLimited(String prefix, String guild, String campaign, String deadline,
                                 String reward, int limit, String stamp, String asOf) {
        throw new UnsupportedOperationException("Deadline settlement requires SQLite storage");
    }
    default boolean supportsLimitedStock() { return false; }
    /** Returns null only when absent. Storage failures must throw. */
    String get(String key);
    /** Inclusive date range, sorted ascending. */
    default List<String> history(String prefix, LocalDate first, LocalDate last) {
        List<String> records = new ArrayList<>();
        for (LocalDate day = first; !day.isAfter(last); day = day.plusDays(1)) {
            String record = get(prefix + day);
            if (record != null) records.add(record);
        }
        return records;
    }
    @Override default void close() {}
}
