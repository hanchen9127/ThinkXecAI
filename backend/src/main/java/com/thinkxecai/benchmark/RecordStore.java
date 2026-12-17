package com.thinkxecai.benchmark;

import com.thinkxecai.benchmark.RecordTable.Column;
import com.thinkxecai.benchmark.RecordTable.Type;
import com.thinkxecai.exception.BizException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * The records in the schema {@code payment_platform}, of one release at a time (ADR 092): two releases may use the same
 * ids, and a tool could not tell which one to read.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RecordStore {

    private static final int BATCH = 1_000;

    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate transactionTemplate;

    /** The release whose records are stored, if any. */
    public Optional<String> storedRelease() {
        return jdbcTemplate.queryForList("SELECT release_id FROM payment_platform.loaded_release", String.class)
                .stream().findFirst();
    }

    /**
     * Stores every record of the release, or none when one does not fit. Records already stored stay as they are; the
     * caller has checked that they are this release's.
     */
    void store(String releaseId, RecordFiles files) {
        if (storedRelease().isPresent()) {
            return;
        }
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.update("INSERT INTO payment_platform.loaded_release (release_id) VALUES (?)", releaseId);
            try (RecordReader reader = new RecordReader(files)) {
                RecordTables.ALL.forEach(table -> store(table, reader));
            }
        });
    }

    /** How many records of each kind are stored, by table name. */
    Map<String, Integer> counts() {
        Map<String, Integer> counts = new LinkedHashMap<>();
        RecordTables.ALL.forEach(table -> counts.put(table.name(),
                jdbcTemplate.queryForObject("SELECT count(*) FROM payment_platform." + table.name(), Integer.class)));
        return counts;
    }

    private void store(RecordTable table, RecordReader reader) {
        String insert = insert(table);
        List<Object[]> batch = new ArrayList<>(BATCH);
        try {
            reader.read(table, record -> {
                batch.add(record);
                if (batch.size() == BATCH) {
                    jdbcTemplate.batchUpdate(insert, batch);
                    batch.clear();
                }
            });
            jdbcTemplate.batchUpdate(insert, batch);
        } catch (DataIntegrityViolationException e) {
            // A repeated id, or a state the table does not know. The database's message may hold the record's values.
            log.warn("The table {} refused a record of the release", table.name(), e);
            throw new BizException(400, "the table " + table.name()
                    + " refuses a record: a repeated id or an unknown state; see the backend log");
        }
    }

    private static String insert(RecordTable table) {
        return "INSERT INTO payment_platform." + table.name() + " ("
                + table.columns().stream().map(Column::name).collect(Collectors.joining(", ")) + ") VALUES ("
                + table.columns().stream().map(column -> column.type() == Type.JSON ? "?::jsonb" : "?")
                        .collect(Collectors.joining(", ")) + ")";
    }
}
