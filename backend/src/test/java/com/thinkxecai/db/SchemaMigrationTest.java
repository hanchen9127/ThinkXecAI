package com.thinkxecai.db;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.exception.FlywayValidateException;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.util.Arrays;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The schema migrations (ADR 068, spec database-migrations), each run against a throwaway database so
 * the shared test database is never baselined or broken. Flyway is configured from the application's
 * own bean, with only the database replaced, so these tests check the settings the backend starts with.
 */
@SpringBootTest
class SchemaMigrationTest {

    private static final String[] V1_SCRIPTS = {
            "db/migration/V1__thinkxecai_schema.sql",
            "db/migration/V2__ecommerce_schema.sql",
            "db/migration/V3__ecommerce_seed.sql"};

    @Autowired
    private Flyway applicationFlyway;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Value("${spring.datasource.url}")
    private String applicationUrl;

    @Value("${spring.datasource.username}")
    private String username;

    @Value("${spring.datasource.password}")
    private String password;

    private String databaseName;
    private DriverManagerDataSource throwaway;
    private JdbcTemplate throwawayJdbc;

    @BeforeEach
    void createThrowawayDatabase() {
        databaseName = "thinkxecai_migration_" + UUID.randomUUID().toString().replace("-", "");
        jdbcTemplate.execute("CREATE DATABASE " + databaseName);
        throwaway = new DriverManagerDataSource(throwawayUrl(), username, password);
        throwawayJdbc = new JdbcTemplate(throwaway);
    }

    @AfterEach
    void dropThrowawayDatabase() {
        jdbcTemplate.execute("DROP DATABASE IF EXISTS " + databaseName + " WITH (FORCE)");
    }

    @Test
    void anEmptyDatabaseGetsTheWholeSchema() {
        MigrateResult result = flyway().migrate();

        assertThat(result.migrationsExecuted).isEqualTo(3);
        assertThat(appliedVersions(flyway())).containsExactly("1", "2", "3");
        assertThat(tableExists("agent")).isTrue();
        assertThat(tableExists("chunk_bge_m3")).isTrue();
        assertThat(throwawayJdbc.queryForObject("SELECT count(*) FROM t_product", Long.class)).isPositive();
    }

    @Test
    void aMigratedDatabaseIsNotMigratedAgain() {
        flyway().migrate();
        UUID agent = insertAgent();

        MigrateResult again = flyway().migrate();

        assertThat(again.migrationsExecuted).isZero();
        assertThat(agentName(agent)).isEqualTo("kept");
    }

    @Test
    void anExistingV1DatabaseKeepsItsData() {
        buildAsVersion1DidWithDbInit();
        UUID agent = insertAgent();
        UUID knowledgeBase = throwawayJdbc.queryForObject(
                "INSERT INTO knowledge_base (name) VALUES ('kept') RETURNING id", UUID.class);
        UUID session = throwawayJdbc.queryForObject(
                "INSERT INTO chat_session (agent_id, title) VALUES (?, 'kept') RETURNING id", UUID.class, agent);

        MigrateResult result = flyway().migrate();

        assertThat(result.migrationsExecuted).isZero();
        assertThat(throwawayJdbc.queryForObject(
                "SELECT version || ' ' || type FROM flyway_schema_history", String.class)).isEqualTo("3 BASELINE");
        assertThat(agentName(agent)).isEqualTo("kept");
        assertThat(throwawayJdbc.queryForObject(
                "SELECT name FROM knowledge_base WHERE id = ?", String.class, knowledgeBase)).isEqualTo("kept");
        assertThat(throwawayJdbc.queryForObject(
                "SELECT agent_id FROM chat_session WHERE id = ?", UUID.class, session)).isEqualTo(agent);
    }

    @Test
    void aFailingMigrationStopsStartupAndIsNotRecorded() {
        String[] locations = Arrays.stream(applicationFlyway.getConfiguration().getLocations())
                .map(Object::toString).toArray(String[]::new);
        Flyway withFailingV4 = Flyway.configure()
                .configuration(applicationFlyway.getConfiguration())
                .dataSource(throwaway)
                .locations(append(locations, "classpath:db/test-migration-failing"))
                .load();

        assertThatThrownBy(withFailingV4::migrate)
                .isInstanceOf(FlywayException.class)
                .hasMessageContaining("V4__fails_on_purpose.sql");
        assertThat(throwawayJdbc.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE version = '4' AND success", Long.class)).isZero();
        assertThat(tableExists("migration_probe")).as("the failed migration's work is rolled back").isFalse();
        assertThat(appliedVersions(flyway())).containsExactly("1", "2", "3");
    }

    @Test
    void anEditedAppliedMigrationStopsStartup() {
        flyway().migrate();
        throwawayJdbc.update("UPDATE flyway_schema_history SET checksum = checksum + 1 WHERE version = '1'");

        assertThatThrownBy(() -> flyway().migrate())
                .isInstanceOf(FlywayValidateException.class)
                .hasMessageContaining("checksum mismatch for migration version 1");
    }

    /** The application's Flyway settings, pointed at the throwaway database. */
    private Flyway flyway() {
        return Flyway.configure()
                .configuration(applicationFlyway.getConfiguration())
                .dataSource(throwaway)
                .load();
    }

    /** What v1's db/init did on an empty volume: the same three scripts, run as plain SQL, no history. */
    private void buildAsVersion1DidWithDbInit() {
        ResourceDatabasePopulator populator = new ResourceDatabasePopulator();
        for (String script : V1_SCRIPTS) {
            populator.addScript(new ClassPathResource(script));
        }
        populator.execute(throwaway);
    }

    private String throwawayUrl() {
        int slash = applicationUrl.lastIndexOf('/');
        int query = applicationUrl.indexOf('?', slash);
        return applicationUrl.substring(0, slash + 1) + databaseName + (query < 0 ? "" : applicationUrl.substring(query));
    }

    private UUID insertAgent() {
        return throwawayJdbc.queryForObject(
                "INSERT INTO agent (name, model) VALUES ('kept', 'deepseek-chat') RETURNING id", UUID.class);
    }

    private String agentName(UUID agent) {
        return throwawayJdbc.queryForObject("SELECT name FROM agent WHERE id = ?", String.class, agent);
    }

    private boolean tableExists(String table) {
        return Boolean.TRUE.equals(throwawayJdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM information_schema.tables WHERE table_schema = 'public' AND table_name = ?)",
                Boolean.class, table));
    }

    private static String[] appliedVersions(Flyway flyway) {
        return Arrays.stream(flyway.info().applied())
                .map(MigrationInfo::getVersion)
                .map(Object::toString)
                .toArray(String[]::new);
    }

    private static String[] append(String[] values, String value) {
        String[] result = Arrays.copyOf(values, values.length + 1);
        result[values.length] = value;
        return result;
    }
}
