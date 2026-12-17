package com.thinkxecai.agent.tool;

import com.thinkxecai.mapper.MapperTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What the database tool's login may read, and that every startup makes it usable (ADR 093), against the real
 * database. A login belongs to the whole server, so the startup tests make and drop one of their own, never the
 * application's.
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class SampleReaderLoginTest extends MapperTestSupport {

    private static final String OWN_LOGIN = "thinkxecai_login_test";

    @Autowired
    private DatabaseTool tool;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private DataSourceProperties dataSource;

    @AfterEach
    void dropOwnLogin() {
        if (ownLoginExists()) {
            jdbcTemplate.execute("DROP OWNED BY " + OWN_LOGIN);
            jdbcTemplate.execute("DROP ROLE " + OWN_LOGIN);
        }
    }

    @Test
    void everySampleTableCanBeRead() {
        List<String> sampleTables = jdbcTemplate.queryForList(
                "SELECT tablename FROM pg_tables WHERE schemaname = 'public' AND tablename LIKE 't\\_%'", String.class);

        assertThat(sampleTables).hasSize(15);
        assertThat(sampleTables).allSatisfy(table ->
                assertThat(query(tool, "SELECT count(*) AS n FROM " + table)).startsWith("| n |").endsWith("(1 row)"));
    }

    @Test
    void noOtherTableCanBeRead() {
        List<String> readable = jdbcTemplate.queryForList("""
                SELECT c.relname FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
                WHERE c.relkind IN ('r', 'p', 'v', 'm', 'f') AND n.nspname = 'public'
                  AND has_table_privilege(?, c.oid, 'SELECT')""", String.class, SampleReaderLogin.USERNAME);

        // The image's extensions put views of their own into the schema; the login sees no other login's queries there.
        readable.removeIf(name -> name.startsWith("pg_stat_statements"));
        assertThat(readable).containsExactlyInAnyOrderElementsOf(SampleReaderLogin.TABLES);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "SELECT * FROM eval_case",
            "SELECT * FROM agent",
            "SELECT * FROM chat_message",
            "SELECT * FROM payment_platform.account",
            "SELECT query_to_xml('SELECT * FROM eval_case', true, true, '')",
            "SELECT rolpassword FROM pg_authid",
            "SELECT pg_read_file('/etc/passwd')",
            "SELECT pg_ls_dir('.')",
            "SELECT set_config('role', 'postgres', true)"})
    void anythingElseIsRefused(String sql) {
        assertThat(query(tool, sql)).startsWith("REFUSED: Query failed: ERROR: permission denied");
    }

    @Test
    void anotherConnectionCannotBeEnded() {
        Integer pid = jdbcTemplate.queryForObject(
                "SELECT pid FROM pg_stat_activity WHERE usename = current_user AND pid <> pg_backend_pid() LIMIT 1",
                Integer.class);

        assertThat(query(tool, "SELECT pg_terminate_backend(" + pid + ")"))
                .startsWith("REFUSED: Query failed: ERROR: permission denied");
    }

    @Test
    void aMissingLoginIsCreated() {
        assertThat(ownLoginExists()).isFalse();

        assertThat(readsSampleData(started("one"))).isTrue();
    }

    @Test
    void aChangedDatabasePasswordIsTakenOver() {
        started("one");

        assertThat(readsSampleData(started("two"))).isTrue();
    }

    @Test
    void aSecondBackendDoesNotLockOutTheFirst() {
        DatabaseTool first = started("one");

        DatabaseTool second = started("one");

        assertThat(readsSampleData(first)).isTrue();
        assertThat(readsSampleData(second)).isTrue();
    }

    @Test
    void backendsCanStartAtTheSameTime() throws Exception {
        int backends = 8;
        try (ExecutorService executor = Executors.newFixedThreadPool(backends)) {
            List<Future<DatabaseTool>> starting = new ArrayList<>();
            for (int i = 0; i < backends; i++) {
                starting.add(executor.submit(() -> started("one")));
            }
            for (Future<DatabaseTool> backend : starting) {
                assertThat(readsSampleData(backend.get())).isTrue();
            }
        }
    }

    /** A right the login no longer should have, such as one an earlier version gave it, ends with the next startup. */
    @Test
    void rightsAndPowersItShouldNotHaveAreTakenAway() {
        started("one");
        jdbcTemplate.execute("GRANT SELECT ON agent TO " + OWN_LOGIN);
        jdbcTemplate.execute("ALTER ROLE " + OWN_LOGIN + " SUPERUSER");

        DatabaseTool restarted = started("one");

        assertThat(query(restarted, "SELECT count(*) FROM agent")).startsWith("REFUSED:");
        assertThat(query(restarted, "SELECT count(*) FROM eval_case")).startsWith("REFUSED:");
    }

    /** The tool of a backend whose database password is {@code databasePassword}, after its startup. */
    private DatabaseTool started(String databasePassword) {
        SampleReaderLogin login = new SampleReaderLogin(jdbcTemplate, transactionTemplate, OWN_LOGIN, databasePassword);
        login.prepare();
        return new DatabaseTool(dataSource, login);
    }

    private static boolean readsSampleData(DatabaseTool tool) {
        return query(tool, "SELECT count(*) AS n FROM t_product").startsWith("| n |");
    }

    private static String query(DatabaseTool tool, String sql) {
        return ToolOutcome.of(() -> tool.databaseQuery(sql));
    }

    private boolean ownLoginExists() {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = ?)", Boolean.class, OWN_LOGIN));
    }
}
