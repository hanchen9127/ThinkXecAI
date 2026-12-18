package com.thinkxecai.datatool;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * What a data tool returns: its records, each with its evidence id, and whether they were cut at the cap (ADR 094).
 * A record's values must be plain JSON values: strings, numbers, booleans, null, or lists and maps of them.
 */
public record DataToolResult(List<Map<String, Object>> records, boolean truncated) {

    /** The most records one call returns (ADR 094). */
    public static final int ROW_CAP = 50;

    /** The key under which each record carries its evidence id, for example {@code sql:payment:pay_1}. */
    public static final String EVIDENCE_ID = "evidenceId";

    public DataToolResult {
        List<Map<String, Object>> copy = new ArrayList<>(records.size());
        for (Map<String, Object> record : records) {
            if (!(record.get(EVIDENCE_ID) instanceof String id) || id.isBlank()) {
                throw new IllegalArgumentException("A data tool record needs its " + EVIDENCE_ID);
            }
            copy.add(Collections.unmodifiableMap(new LinkedHashMap<>(record)));
        }
        records = Collections.unmodifiableList(copy);
        if (records.size() > ROW_CAP) {
            throw new IllegalArgumentException(records.size() + " records, more than " + ROW_CAP);
        }
    }

    /**
     * The records of a query that fetched at most {@link #ROW_CAP} + 1 rows: more than the cap means there were more,
     * so the first {@code ROW_CAP} are kept and the result is truncated.
     */
    public static DataToolResult capped(List<Map<String, Object>> fetched) {
        Objects.requireNonNull(fetched, "fetched");
        if (fetched.size() > ROW_CAP) {
            return new DataToolResult(fetched.subList(0, ROW_CAP), true);
        }
        return new DataToolResult(fetched, false);
    }

    /** No more records than the cap, and none cut. */
    public static DataToolResult of(List<Map<String, Object>> records) {
        return new DataToolResult(records, false);
    }

    /** The evidence ids in the records' order. */
    public List<String> evidenceIds() {
        return records.stream().map(record -> (String) record.get(EVIDENCE_ID)).toList();
    }

}
