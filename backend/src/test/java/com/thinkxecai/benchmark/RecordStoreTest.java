package com.thinkxecai.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.db.OwnDatabase;
import com.thinkxecai.exception.BizException;
import com.thinkxecai.mapper.MapperTestSupport;
import com.thinkxecai.service.impl.MarkdownParserServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * What an import stores of a release's records (spec benchmark-import, ADR 092), on a database of its own. The expected
 * records are read here from the fixture's files, column by column, not through the list the import uses.
 */
@ContextConfiguration(initializers = OwnDatabase.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class RecordStoreTest extends MapperTestSupport {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String REQUESTS = "data/generated/canonical/runtime/api_requests.jsonl";

    /** Each table's source, and its own id in the release. */
    private static final Map<String, String> SQLITE_TABLES = Map.ofEntries(
            Map.entry("account", "accounts"), Map.entry("plan_change", "plan_changes"),
            Map.entry("feature_flag", "feature_flags"), Map.entry("api_key", "api_keys"),
            Map.entry("customer", "customers"), Map.entry("payment", "payments"), Map.entry("refund", "refunds"),
            Map.entry("subscription", "subscriptions"), Map.entry("invoice", "invoices"),
            Map.entry("invoice_payment_attempt", "invoice_payment_attempts"), Map.entry("event", "events"),
            Map.entry("webhook_endpoint", "webhook_endpoints"), Map.entry("webhook_delivery", "webhook_deliveries"));
    private static final Map<String, String> RUNTIME_FILES = Map.of(
            "webhook_delivery_attempt", "webhook_delivery_attempts.jsonl", "api_request", "api_requests.jsonl",
            "usage_bucket", "usage_buckets.jsonl", "service_incident", "service_incidents.jsonl");

    /** What an import leaves out of every record, by design. */
    private static final Set<String> LEFT_OUT = Set.of("run_id", "schema_version", "scenario_id", "idempotency_key_hash");
    private static final Map<String, String> RENAMED =
            Map.of("scopes_json", "scopes", "metadata_json", "metadata", "interval", "billing_interval");

    @Autowired
    private RecordStore store;

    @TempDir
    private Path temp;

    private Path release;

    @BeforeEach
    void copyTheFixture() {
        release = BenchmarkFixture.copyTo(temp.resolve("release"));
    }

    @AfterEach
    void clearRecords() {
        OwnDatabase.clearRecords(jdbcTemplate);
    }

    // Scenarios: A record keeps its values; A record points at a missing one
    @Test
    void everyRecordKeepsItsValues() throws Exception {
        store();

        assertThat(store.storedRelease()).contains(BenchmarkFixture.RELEASE_ID);
        for (Map.Entry<String, String> table : SQLITE_TABLES.entrySet()) {
            assertSameRecords(table.getKey(), sqliteRecords(table.getValue()));
        }
        for (Map.Entry<String, String> table : RUNTIME_FILES.entrySet()) {
            assertSameRecords(table.getKey(), runtimeRecords(table.getValue(), !table.getKey().equals("usage_bucket")));
        }
        assertThat(count("payment_platform.payment p", "p.account_id = 'acct_fx_404' AND NOT EXISTS "
                + "(SELECT 1 FROM payment_platform.account a WHERE a.account_id = p.account_id)")).isEqualTo(1);
    }

    // Scenario: Hidden data stays out
    @Test
    void nothingHiddenIsStoredInAnyTable() throws Exception {
        assertThat(Files.readString(release.resolve(REQUESTS))).contains("fx_hidden");
        assertThat(sqliteRecords("event_journal").toString()).contains("fx_hidden");

        store();

        List<String> tables = jdbcTemplate.queryForList("SELECT schemaname || '.' || quote_ident(tablename) FROM pg_tables "
                + "WHERE schemaname IN ('public', 'payment_platform')", String.class);
        assertThat(tables).hasSizeGreaterThan(30);
        assertThat(tables).allSatisfy(table ->
                assertThat(count(table + " t", "t::text LIKE '%fx_hidden%'")).as(table).isZero());
        assertThat(jdbcTemplate.queryForList("SELECT tablename FROM pg_tables WHERE schemaname = 'payment_platform'",
                String.class)).hasSize(18).doesNotContain("event_journal", "scenario_execution");
    }

    // Scenario: An unlisted column is ignored
    @Test
    void anUnlistedColumnIsNotStored() {
        BenchmarkFixture.changeRecords(release, "ALTER TABLE refunds ADD COLUMN reviewer_note TEXT DEFAULT 'extra_fx'");
        BenchmarkFixture.rehash(release);

        store();

        assertThat(count("payment_platform.refund r", "true")).isEqualTo(2);
        assertThat(count("payment_platform.refund r", "r::text LIKE '%extra_fx%'")).isZero();
    }

    // Scenario: A listed column is missing
    @Test
    void aMissingColumnOrTableIsNamed() {
        BenchmarkFixture.changeRecords(release, "ALTER TABLE refunds DROP COLUMN mode");
        assertRefused("the release's table refunds has no column mode");

        BenchmarkFixture.changeRecords(release, "DROP TABLE refunds");
        assertRefused("the release has no table refunds");
    }

    // Scenario: A value of the wrong type fails the import
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "UPDATE refunds SET created_at = 'yesterday'|refund record 1: created_at is not a time with its zone",
            "UPDATE refunds SET created_at = '2026-04-04T08:00:00'|refund record 1: created_at is not a time with its zone",
            "UPDATE refunds SET amount = 'much'|refund record 1: amount is not a whole number",
            "UPDATE refunds SET amount = 1.5|refund record 1: amount is not a whole number",
            "UPDATE refunds SET amount = NULL|refund record 1: has no amount",
            "UPDATE feature_flags SET enabled = 2 WHERE environment = 'sandbox'|feature_flag record 2: enabled is not true or false",
            "UPDATE api_keys SET scopes_json = '[broken'|api_key record 1: scopes_json is not JSON",
            "UPDATE accounts SET name = x'00ff'|account record 1: name is not text",
            "UPDATE accounts SET name = char(65, 0)|account record 1: name has a zero character, which PostgreSQL cannot store",
            "UPDATE api_keys SET scopes_json = '{\"a\": [\"\\u0000\"]}'|api_key record 1: scopes_json has a zero character, which PostgreSQL cannot store",
            "UPDATE api_keys SET scopes_json = '{\"\\u0000\": 1}'|api_key record 1: scopes_json has a zero character, which PostgreSQL cannot store",
            "UPDATE api_keys SET scopes_json = '[\"\\ud800\"]'|the table api_key refuses a record: a value it cannot store; see the backend log",
            "UPDATE webhook_endpoints SET secret_version = 2147483648|webhook_endpoint record 1: secret_version is not a whole number up to 2,147,483,647",
            "UPDATE refunds SET status = 'lost'|the table refund refuses a record: a repeated id or an unknown state; see the backend log",
            "UPDATE payments SET payment_id = 'pay_fx_1'|the table payment refuses a record: a repeated id or an unknown state; see the backend log"})
    void aRecordThatDoesNotFitLeavesNoneStored(String change, String problem) {
        BenchmarkFixture.changeRecords(release, change);

        assertRefused(problem);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "\"latency_ms\": 1000|\"latency_ms\": \"slow\"|api_request record 2: latency_ms is not a whole number up to 2,147,483,647",
            "\"latency_ms\": 1000|\"latency_ms\": 99999999999999999999|api_request record 2: latency_ms is not a whole number up to 2,147,483,647",
            "\"latency_ms\": 1000, |''|api_request record 2: has no latency_ms",
            "\"http_status\": 200|\"http_status\": null|api_request record 2: has no http_status",
            "\"route\": \"/v2/rides/{id}\"|\"route\": 7|api_request record 2: route is not text"})
    void aRuntimeRecordThatDoesNotFitLeavesNoneStored(String from, String to, String problem) throws IOException {
        replaceInRequests(from, to);

        assertRefused(problem);
    }

    @Test
    void aRuntimeLineThatIsNoRecordIsRefused() throws IOException {
        for (String line : List.of("{broken", "[]")) {
            BenchmarkFixture.copyTo(release);
            Path requests = release.resolve(REQUESTS);
            Files.writeString(requests, Files.readString(requests) + "\n" + line + "\n");
            assertRefused("api_request record 3: is not a JSON object");
        }
    }

    // Scenario: The SQLite file cannot be opened
    @Test
    void aSqliteFileThatCannotBeOpenedIsNamedSo() throws IOException {
        Path sqlite = release.resolve(BenchmarkFixture.RECORDS);
        byte[] writeAheadLog = Files.readAllBytes(sqlite);
        // The header's two format versions; 2 is a database that uses a write-ahead log.
        writeAheadLog[18] = 2;
        writeAheadLog[19] = 2;
        for (byte[] content : List.of(new byte[0], "no database, only text".getBytes(StandardCharsets.UTF_8), writeAheadLog)) {
            Files.write(sqlite, content);
            assertRefused("the release's SQLite file cannot be opened: it must be a whole SQLite database that does not "
                    + "use a write-ahead log");
        }
    }

    @Test
    void numbersInsideJsonAreStoredAsWritten() throws IOException {
        replaceInRequests("\"request_details\": {}", "\"request_details\": {\"exact\": 12345678901234567890.1234567890}");
        BenchmarkFixture.rehash(release);

        store();

        assertThat(jdbcTemplate.queryForList("SELECT request_details ->> 'exact' FROM payment_platform.api_request WHERE request_details ? 'exact'",
                String.class)).containsExactly("12345678901234567890.1234567890");
    }

    /** As deep as Jackson reads, on a small stack, so that the test does not depend on how warm the JVM is. */
    @Test
    void deeplyNestedJsonIsRead() throws Exception {
        String nested = "[".repeat(999) + "]".repeat(999);
        BenchmarkFixture.changeRecords(release, "UPDATE api_keys SET scopes_json = '" + nested + "'");
        BenchmarkFixture.rehash(release);
        RecordFiles files = ReleaseReader.read(release, new MarkdownParserServiceImpl()).records();
        RecordTable apiKeys = RecordTables.ALL.stream().filter(table -> table.name().equals("api_key")).findFirst().orElseThrow();

        FutureTask<List<Object[]>> reading = new FutureTask<>(() -> {
            List<Object[]> records = new ArrayList<>();
            try (RecordReader reader = new RecordReader(files)) {
                reader.read(apiKeys, records::add);
            }
            return records;
        });
        new Thread(null, reading, "small stack", 256 * 1024).start();

        assertThat(reading.get(30, TimeUnit.SECONDS)).hasSize(2).allSatisfy(record -> assertThat(record).contains(nested));
    }

    /** The database is held outside the Java heap until it is closed. */
    @Test
    void aClosedReaderHoldsNoDatabase() {
        RecordReader reader = new RecordReader(ReleaseReader.read(release, new MarkdownParserServiceImpl()).records());
        reader.close();

        assertThatThrownBy(() -> reader.read(RecordTables.ALL.get(0), record -> { })).isInstanceOf(BizException.class);
    }

    /** One release's records are held at a time, whatever an import does. */
    @Test
    void theTablesCannotNameASecondRelease() {
        store();

        for (boolean onlyOne : new boolean[]{true, false}) {
            assertThatThrownBy(() -> jdbcTemplate.update(
                    "INSERT INTO payment_platform.loaded_release (only_one, release_id) VALUES (?, 'another')", onlyOne))
                    .isInstanceOf(DataIntegrityViolationException.class);
        }
    }

    /** So that {@link #everyRecordKeepsItsValues()} compares both cases of every column that may be empty. */
    @Test
    void theFixtureHasEveryOptionalColumnBothEmptyAndFilled() {
        store();

        for (RecordTable table : RecordTables.ALL) {
            table.columns().stream().filter(RecordTable.Column::optional).forEach(column -> {
                for (String condition : List.of(" IS NULL", " IS NOT NULL")) {
                    assertThat(count("payment_platform." + table.name(), column.name() + condition))
                            .as(table.name() + "." + column.name() + condition).isPositive();
                }
            });
        }
    }

    /** More records than one batch, so the last, shorter batch is stored too. */
    @Test
    void everyRecordOfALargeTableIsStored() {
        BenchmarkFixture.changeRecords(release, "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < 2500) "
                + "INSERT INTO events SELECT 'run_fx', 'evt_many_' || i, 'acct_fx_1', 'production', 'test.ping', 'v2', "
                + "NULL, NULL, '2026-04-02T08:00:02Z', 'hash', NULL FROM n");
        BenchmarkFixture.rehash(release);

        store();

        assertThat(count("payment_platform.event", "true")).isEqualTo(2502);
    }

    private void store() {
        Release read = ReleaseReader.read(release, new MarkdownParserServiceImpl());
        store.store(read.releaseId(), read.records());
    }

    private void assertRefused(String problem) {
        BenchmarkFixture.rehash(release);

        assertThatThrownBy(this::store).isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(400))
                .hasMessage(problem);
        assertThat(store.storedRelease()).isEmpty();
        assertThat(count("payment_platform.account", "true")).isZero();
    }

    private void replaceInRequests(String from, String to) throws IOException {
        Path requests = release.resolve(REQUESTS);
        String text = Files.readString(requests, StandardCharsets.UTF_8);
        assertThat(text).contains(from);
        Files.writeString(requests, text.replace(from, to), StandardCharsets.UTF_8);
    }

    /** The table holds exactly {@code expected}, with every column compared and no column beyond them. */
    private void assertSameRecords(String table, List<Map<String, Object>> expected) {
        List<Map<String, Object>> stored = jdbcTemplate.queryForList("SELECT * FROM payment_platform." + table);
        assertThat(expected).as(table).isNotEmpty();
        assertThat(stored.stream().map(RecordStoreTest::comparable).toList()).as(table)
                .containsExactlyInAnyOrderElementsOf(expected.stream().map(RecordStoreTest::comparable).toList());
    }

    /** One form for a value from any of the three sources: an instant, a number, parsed JSON, or text. */
    private static Map<String, Object> comparable(Map<String, Object> record) {
        Map<String, Object> result = new LinkedHashMap<>();
        record.forEach((name, value) -> {
            if (!LEFT_OUT.contains(name)) {
                result.put(RENAMED.getOrDefault(name, name), comparable(value));
            }
        });
        return result;
    }

    private static Object comparable(Object value) {
        if (value instanceof Timestamp time) {
            return time.toInstant();
        }
        if (value instanceof Boolean flag) {
            return flag ? 1L : 0L;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value == null) {
            return null;
        }
        String text = value.toString();
        if (text.startsWith("{") || text.startsWith("[")) {
            try {
                return JSON.readTree(text);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }
        return text.matches("\\d{4}-\\d{2}-\\d{2}T.*") ? OffsetDateTime.parse(text).toInstant() : text;
    }

    private List<Map<String, Object>> sqliteRecords(String table) throws SQLException {
        List<Map<String, Object>> records = new ArrayList<>();
        try (Connection sqlite = DriverManager.getConnection("jdbc:sqlite:" + release.resolve(BenchmarkFixture.RECORDS));
             Statement statement = sqlite.createStatement();
             ResultSet rows = statement.executeQuery("SELECT * FROM " + table)) {
            while (rows.next()) {
                Map<String, Object> record = new LinkedHashMap<>();
                for (int i = 1; i <= rows.getMetaData().getColumnCount(); i++) {
                    record.put(rows.getMetaData().getColumnName(i), rows.getObject(i));
                }
                records.add(record);
            }
        }
        return records;
    }

    /** {@code ownId}: the kind has an id of its own, from which its evidence id follows, so only the id is stored. */
    private List<Map<String, Object>> runtimeRecords(String file, boolean ownId) throws IOException {
        List<Map<String, Object>> records = new ArrayList<>();
        for (String line : Files.readAllLines(release.resolve("data/generated/canonical/runtime/" + file))) {
            Map<String, Object> record = new LinkedHashMap<>();
            JsonNode node = JSON.readTree(line);
            node.fields().forEachRemaining(field -> {
                JsonNode value = field.getValue();
                record.put(field.getKey(), value.isNull() ? null : value.isNumber() ? (Object) value.longValue()
                        : value.isTextual() ? value.textValue() : value.toString());
            });
            if (ownId) {
                record.remove("evidence_id");
            }
            records.add(record);
        }
        return records;
    }

    private int count(String from, String where) {
        return countRows(from, where);
    }
}
