package com.company.componentreport.support;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Helpers for turning SQL rows into JSON-friendly maps and paged results. */
public final class Rows {

    private Rows() {}

    public record Paged(List<Map<String, Object>> items, long total, int page, int size) {}

    /** Converts SQL timestamps to Instants (ISO-8601 in JSON) and drops helper columns starting with "_". */
    public static List<Map<String, Object>> clean(List<Map<String, Object>> rows) {
        List<Map<String, Object>> result = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            Map<String, Object> out = new LinkedHashMap<>();
            row.forEach((key, value) -> {
                if (key.startsWith("_")) {
                    return;
                }
                out.put(key, value instanceof Timestamp ts ? ts.toInstant() : value);
            });
            result.add(out);
        }
        return result;
    }

    /** Builds a page of results from rows that carry a "_total" column (count(*) over ()). */
    public static Paged paged(List<Map<String, Object>> rows, int page, int size) {
        long total = rows.isEmpty() ? 0 : ((Number) rows.getFirst().get("_total")).longValue();
        return new Paged(clean(rows), total, page, size);
    }

    public static Object instant(Object value) {
        return value instanceof Timestamp ts ? ts.toInstant() : value;
    }

    public static Instant toInstant(Object value) {
        return value instanceof Timestamp ts ? ts.toInstant() : null;
    }
}
