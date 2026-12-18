package com.thinkxecai.datatool.payment;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.datatool.DataToolResult;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.postgresql.util.PGobject;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Runs the payment platform pack's fixed statements (ADR 094 §2): bound values only, in a read-only transaction with
 * a statement timeout, and turns each row into a record of plain JSON values. A column {@code x} that comes with a
 * column {@code x__unknown} that is true is shown as {@link #NOT_KNOWN}: its value at the tool's time is not known
 * (ADR 092), and the later value is not shown in its place.
 */
@Component
public class PlatformDatabase {

    /** The value of a field whose value at the tool's time the records cannot give. */
    public static final String NOT_KNOWN = "not known";

    /** Rows fetched by a list: one more than the cap, so a cut list can say so. */
    static final int FETCH = DataToolResult.ROW_CAP + 1;

    static final String UNKNOWN_SUFFIX = "__unknown";

    private static final String STATEMENT_TIMEOUT = "5s";

    private final NamedParameterJdbcTemplate jdbc;
    private final TransactionTemplate readOnly;
    private final ObjectMapper objectMapper;

    public PlatformDatabase(NamedParameterJdbcTemplate jdbc, PlatformTransactionManager transactionManager,
                            ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.readOnly = new TransactionTemplate(transactionManager);
        this.readOnly.setReadOnly(true);
        this.readOnly.setPropagationBehavior(TransactionTemplate.PROPAGATION_REQUIRES_NEW);
        this.objectMapper = objectMapper;
    }

    /** Runs {@code work} in one read-only transaction whose statements may take at most 5 seconds each. */
    public <T> T read(Function<Reader, T> work) {
        return readOnly.execute(status -> {
            jdbc.getJdbcTemplate().execute("SET TRANSACTION READ ONLY");
            jdbc.getJdbcTemplate().execute("SET LOCAL statement_timeout = '" + STATEMENT_TIMEOUT + "'");
            return work.apply(new Reader());
        });
    }

    /** {@code expr AS alias}, shown as not known when {@code unknownWhen} holds. */
    static String known(String expr, String alias, String unknownWhen) {
        return "CASE WHEN " + unknownWhen + " THEN NULL ELSE " + expr + " END AS " + alias
                + ", COALESCE(" + unknownWhen + ", false) AS " + alias + UNKNOWN_SUFFIX;
    }

    /** A timestamp column, left out (null) when it is after the tool's time {@code :t}. */
    static String until(String column, String alias) {
        return "CASE WHEN " + column + " <= :t THEN " + column + " END AS " + alias;
    }

    /** A text parameter, typed so that a missing value binds as a null text. */
    static void text(MapSqlParameterSource params, String name, String value) {
        params.addValue(name, value, Types.VARCHAR);
    }

    /** A time parameter, bound as a timestamp with its offset. */
    static void time(MapSqlParameterSource params, String name, OffsetDateTime value) {
        params.addValue(name, value, Types.TIMESTAMP_WITH_TIMEZONE);
    }

    /** Queries inside {@link #read}. */
    public final class Reader {

        private Reader() {
        }

        /** The rows of {@code sql}, each as a record. */
        public List<Map<String, Object>> rows(String sql, MapSqlParameterSource params) {
            List<Map<String, Object>> rows = jdbc.queryForList(sql, params);
            List<Map<String, Object>> records = new ArrayList<>(rows.size());
            for (Map<String, Object> row : rows) {
                records.add(record(row));
            }
            return records;
        }

        /** The single value of the first row of {@code sql}, or null with no row. */
        public <T> T value(String sql, MapSqlParameterSource params, Class<T> type) {
            List<T> values = jdbc.queryForList(sql, params, type);
            return values.isEmpty() ? null : values.getFirst();
        }
    }

    private Map<String, Object> record(Map<String, Object> row) {
        Map<String, Object> record = new LinkedHashMap<>();
        for (Map.Entry<String, Object> column : row.entrySet()) {
            String name = column.getKey();
            if (name.endsWith(UNKNOWN_SUFFIX)) {
                continue;
            }
            record.put(name, Boolean.TRUE.equals(row.get(name + UNKNOWN_SUFFIX)) ? NOT_KNOWN : json(column.getValue()));
        }
        return Collections.unmodifiableMap(record);
    }

    private Object json(Object value) {
        if (value instanceof Timestamp timestamp) {
            return DateTimeFormatter.ISO_INSTANT.format(timestamp.toInstant());
        }
        if (value instanceof PGobject object && object.getType() != null && object.getType().startsWith("json")) {
            try {
                return object.getValue() == null ? null : objectMapper.readValue(object.getValue(), Object.class);
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("A record's JSON value cannot be read", e);
            }
        }
        return value;
    }

}
