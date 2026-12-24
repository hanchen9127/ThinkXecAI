package com.thinkxecai.db;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.exception.FlywayValidateException;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The schema migrations (ADR 068, spec database-migrations), each run against a throwaway database so
 * the shared test database is never baselined or broken. Flyway is configured from the application's
 * own bean, with only the database replaced, so these tests check the settings the backend starts with.
 * Expected versions come from the scripts Flyway finds, so a new migration needs no change here.
 */
@SpringBootTest
class SchemaMigrationTest {

    /** The last migration version that makes up the v1 schema; an existing v1 database is baselined here. */
    private static final String V1_LAST_VERSION = "3";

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

    private ThrowawayDatabase database;
    private DriverManagerDataSource throwaway;
    private JdbcTemplate throwawayJdbc;

    @BeforeEach
    void createThrowawayDatabase() {
        database = ThrowawayDatabase.create(applicationUrl, username, password);
        throwaway = new DriverManagerDataSource(database.url(), username, password);
        throwawayJdbc = new JdbcTemplate(throwaway);
    }

    @AfterEach
    void dropThrowawayDatabase() {
        database.drop();
    }

    @Test
    void anEmptyDatabaseGetsTheWholeSchema() {
        List<String> scripts = versionsOf(flyway().info().pending());

        MigrateResult result = flyway().migrate();

        assertThat(scripts).startsWith("1", "2", V1_LAST_VERSION);
        assertThat(result.migrationsExecuted).isEqualTo(scripts.size());
        assertThat(versionsOf(flyway().info().applied())).isEqualTo(scripts);
        assertThat(tableExists("agent")).isTrue();
        assertThat(tableExists("chunk_bge_m3")).isTrue();
        assertThat(throwawayJdbc.queryForObject("SELECT count(*) FROM t_product", Long.class)).isPositive();
    }

    /**
     * A new database of the ParadeDB image already holds the image's extensions, which put views in
     * {@code public} and add schemas of their own (ADR 084). Created here too, so the scenario holds on a volume
     * whose template does not carry them: they belong to extensions, so the database still counts as empty.
     */
    @Test
    void aNewDatabaseOfTheImageIsMigratedFromTheFirstVersion() {
        throwawayJdbc.execute("CREATE EXTENSION IF NOT EXISTS vector");
        throwawayJdbc.execute("CREATE EXTENSION IF NOT EXISTS pg_search");
        throwawayJdbc.execute("CREATE EXTENSION IF NOT EXISTS pg_stat_statements");
        List<String> scripts = versionsOf(flyway().info().pending());

        MigrateResult result = flyway().migrate();

        assertThat(scripts).startsWith("1", "2", V1_LAST_VERSION);
        assertThat(result.migrationsExecuted).isEqualTo(scripts.size());
        assertThat(Arrays.stream(flyway().info().applied()).map(info -> info.getType().name()))
                .doesNotContain("BASELINE");
        assertThat(tableExists("chunk_bge_m3")).isTrue();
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
        MigrationVersion v1Last = MigrationVersion.fromVersion(V1_LAST_VERSION);
        List<String> afterV1 = Arrays.stream(flyway().info().pending())
                .filter(migration -> migration.getVersion().compareTo(v1Last) > 0)
                .map(migration -> migration.getVersion().toString())
                .toList();
        buildAsVersion1DidWithDbInit(V1_SCRIPTS);
        UUID agent = insertAgent();
        UUID knowledgeBase = throwawayJdbc.queryForObject(
                "INSERT INTO knowledge_base (name) VALUES ('kept') RETURNING id", UUID.class);
        UUID session = throwawayJdbc.queryForObject(
                "INSERT INTO chat_session (agent_id, title) VALUES (?, 'kept') RETURNING id", UUID.class, agent);

        MigrateResult result = flyway().migrate();

        MigrationInfo[] history = flyway().info().applied();
        assertThat(history[0].getVersion()).hasToString(V1_LAST_VERSION);
        assertThat(history[0].getType().isBaseline()).isTrue();
        assertThat(result.migrationsExecuted).isEqualTo(afterV1.size());
        assertThat(versionsOf(Arrays.copyOfRange(history, 1, history.length))).isEqualTo(afterV1);
        assertThat(agentName(agent)).isEqualTo("kept");
        assertThat(throwawayJdbc.queryForObject(
                "SELECT name FROM knowledge_base WHERE id = ?", String.class, knowledgeBase)).isEqualTo("kept");
        assertThat(throwawayJdbc.queryForObject(
                "SELECT agent_id FROM chat_session WHERE id = ?", UUID.class, session)).isEqualTo(agent);
        assertTheKeywordIndexIsTheSame();
        assertThat(indexesOnTheEmbeddings()).isEmpty();
    }

    // Scenario: An agent from before the change (ADR 071)
    @Test
    void agentsStoredBeforeTheModeColumnBecomeNaiveAndKeepTheirSettings() {
        buildAsVersion1DidWithDbInit(V1_SCRIPTS);
        UUID agent = throwawayJdbc.queryForObject("""
                INSERT INTO agent (name, model, allowed_tools, chat_options)
                VALUES ('kept', 'qwen3.8-flash', '["emailTool"]',
                        '{"temperature": 0.2, "topP": 0.9, "messageLength": 30}')
                RETURNING id""", UUID.class);

        flyway().migrate();

        Map<String, Object> row = throwawayJdbc.queryForMap(
                "SELECT name, model, rag_mode, allowed_tools::text AS tools, chat_options->>'messageLength' AS length "
                        + "FROM agent WHERE id = ?", agent);
        assertThat(row).containsEntry("rag_mode", "NAIVE")
                .containsEntry("name", "kept")
                .containsEntry("model", "qwen3.8-flash")
                .containsEntry("tools", "[\"emailTool\"]")
                .containsEntry("length", "30");
    }

    // Scenarios: A stored agent keeps its mode, A new agent without a mode is Hybrid (ADR 090)
    @Test
    void theNewDefaultModeAppliesToNewAgentsOnly() {
        Flyway.configure().configuration(flyway().getConfiguration()).target("13").load().migrate();
        throwawayJdbc.update("INSERT INTO agent (name, model) VALUES ('before', 'deepseek-chat')");

        flyway().migrate();

        throwawayJdbc.update("INSERT INTO agent (name, model) VALUES ('after', 'deepseek-flash')");
        assertThat(throwawayJdbc.queryForList("SELECT rag_mode FROM agent ORDER BY name DESC", String.class))
                .containsExactly("NAIVE", "HYBRID");
    }

    // Scenario: Upgrading a database with agents (agent-management, ADR 083)
    @Test
    void existingAgentsGainAnEmptyPackListAndKeepTheirSettings() {
        Flyway.configure().configuration(flyway().getConfiguration()).target("15").load().migrate();
        UUID agent = throwawayJdbc.queryForObject("""
                INSERT INTO agent (name, model, rag_mode, allowed_tools)
                VALUES ('kept', 'deepseek-chat', 'HYBRID', '["emailTool"]') RETURNING id""", UUID.class);

        flyway().migrate();

        Map<String, Object> row = throwawayJdbc.queryForMap("SELECT name, rag_mode, allowed_tools::text AS tools, "
                + "allowed_tool_packs::text AS packs FROM agent WHERE id = ?", agent);
        assertThat(row).containsEntry("name", "kept")
                .containsEntry("rag_mode", "HYBRID")
                .containsEntry("tools", "[\"emailTool\"]")
                .containsEntry("packs", "[]");
    }

    // Scenario: Migrating a database with rows (retrieval-log, knowledge tool rows)
    @Test
    void storedLogRowsAreKeptAndKnowledgeToolRowsCanBeWritten() {
        Flyway.configure().configuration(flyway().getConfiguration()).target("16").load().migrate();
        UUID session = throwawayJdbc.queryForObject(
                "INSERT INTO chat_session (agent_id, title) VALUES (?, 'kept') RETURNING id", UUID.class, insertAgent());
        UUID message = throwawayJdbc.queryForObject(
                "INSERT INTO chat_message (session_id, role, content) VALUES (?, 'user', 'kept') RETURNING id",
                UUID.class, session);
        String row = "INSERT INTO retrieval_log (session_id, trigger_message_id, kind, mode, query, filters, kb_ids, "
                + "chunks, duration_ms) VALUES (?, ?, ?, 'HYBRID', 'q', '{}', '[]', '[]', 1)";
        throwawayJdbc.update(row, session, message, "RETRIEVAL");
        throwawayJdbc.update(row, session, message, "DATA_TOOL");
        assertThatThrownBy(() -> throwawayJdbc.update(row, session, message, "KNOWLEDGE_TOOL"))
                .isInstanceOf(DataIntegrityViolationException.class);

        flyway().migrate();

        assertThat(throwawayJdbc.queryForList("SELECT kind FROM retrieval_log ORDER BY created_at", String.class))
                .containsExactly("RETRIEVAL", "DATA_TOOL");
        throwawayJdbc.update(row, session, message, "KNOWLEDGE_TOOL");
        assertThatThrownBy(() -> throwawayJdbc.update(row, session, message, "OTHER"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(throwawayJdbc.queryForObject("SELECT count(*) FROM retrieval_log", Long.class)).isEqualTo(3);
    }

    // Migrating a database with chats (case-conditions, ADR 096)
    @Test
    void aDatabaseWithChatsGainsAnEmptyChangeLogThatChecksItsRows() {
        Flyway.configure().configuration(flyway().getConfiguration()).target("17").load().migrate();
        UUID session = throwawayJdbc.queryForObject(
                "INSERT INTO chat_session (agent_id, title) VALUES (?, 'kept') RETURNING id", UUID.class, insertAgent());
        UUID message = throwawayJdbc.queryForObject(
                "INSERT INTO chat_message (session_id, role, content) VALUES (?, 'user', 'kept') RETURNING id",
                UUID.class, session);

        flyway().migrate();

        assertThat(throwawayJdbc.queryForObject("SELECT count(*) FROM condition_extraction", Long.class)).isZero();
        assertThat(throwawayJdbc.queryForObject(
                "SELECT content FROM chat_message WHERE id = ?", String.class, message)).isEqualTo("kept");
        UUID extraction = throwawayJdbc.queryForObject("INSERT INTO condition_extraction (session_id, message_id, status) "
                + "VALUES (?, ?, 'OK') RETURNING id", UUID.class, session, message);
        String row = "INSERT INTO session_condition (extraction_id, position, field, kind, value, action, replaces) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?)";
        throwawayJdbc.update(row, extraction, 0, "environment", "SCOPE", "production", "SET", "sandbox");
        throwawayJdbc.update(row, extraction, 1, "paymentId", "ID", "pay_A1", "CLEAR", null);
        assertThatThrownBy(() -> throwawayJdbc.update(row, extraction, 2, "environment", "SCOPE", "x", "CLEAR", null))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> throwawayJdbc.update(row, extraction, 1, "paymentId", "ID", "pay_B2", "SET", null))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> throwawayJdbc.update("INSERT INTO condition_extraction (session_id, message_id, status) "
                + "VALUES (?, ?, 'OK')", session, message)).isInstanceOf(DataIntegrityViolationException.class);

        throwawayJdbc.update("DELETE FROM chat_session WHERE id = ?", session);

        assertThat(throwawayJdbc.queryForObject("SELECT count(*) FROM session_condition", Long.class)).isZero();
    }

    // Migrating a database with runs and sessions (evaluation, ADR 097)
    @Test
    void storedRunsBecomeRetrievalRunsAndStoredSessionsStayChats() {
        Flyway.configure().configuration(flyway().getConfiguration()).target("18").load().migrate();
        UUID agent = insertAgent();
        UUID chat = throwawayJdbc.queryForObject(
                "INSERT INTO chat_session (agent_id, title) VALUES (?, 'kept') RETURNING id", UUID.class, agent);
        UUID dataset = throwawayJdbc.queryForObject(
                "INSERT INTO eval_dataset (name, source) VALUES ('kept', 'MANUAL') RETURNING id", UUID.class);
        UUID earlier = throwawayJdbc.queryForObject("""
                INSERT INTO eval_run (dataset_id, strategies, k_values, filters, status, cases_total, finished_at)
                VALUES (?, '["naive"]', '[3]', '{}', 'COMPLETED', 1, now()) RETURNING id""", UUID.class, dataset);

        Flyway.configure().configuration(flyway().getConfiguration()).target("19").load().migrate();

        assertThat(throwawayJdbc.queryForMap("SELECT kind, agent_id, agent FROM eval_run WHERE id = ?", earlier))
                .containsEntry("kind", "RETRIEVAL").containsEntry("agent_id", null).containsEntry("agent", null);
        assertThat(throwawayJdbc.queryForMap("SELECT title, eval_run_id FROM chat_session WHERE id = ?", chat))
                .containsEntry("title", "kept").containsEntry("eval_run_id", null);

        String insertRun = "INSERT INTO eval_run (dataset_id, kind, agent_id, agent, strategies, k_values, filters, "
                + "status, cases_total, finished_at) VALUES (?, ?, ?, ?::jsonb, '[]', '[]', '{}', 'COMPLETED', 1, now()) "
                + "RETURNING id";
        assertThatThrownBy(() -> throwawayJdbc.queryForObject(insertRun, UUID.class, dataset, "AGENTIC", null, null))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> throwawayJdbc.queryForObject(insertRun, UUID.class, dataset, "RETRIEVAL", agent, "{}"))
                .isInstanceOf(DataIntegrityViolationException.class);
        UUID run = throwawayJdbc.queryForObject(insertRun, UUID.class, dataset, "AGENTIC", agent, "{}");
        UUID session = throwawayJdbc.queryForObject("INSERT INTO chat_session (agent_id, title, eval_run_id) "
                + "VALUES (?, 'case', ?) RETURNING id", UUID.class, agent, run);
        UUID evalCase = throwawayJdbc.queryForObject("""
                INSERT INTO eval_case (dataset_id, external_id, question, question_type, difficulty, split,
                                       alignment_status, source)
                VALUES (?, 'Q-1', 'q', 'MULTI_HOP', 1, 'DEV', 'ALIGNED', 'MANUAL')
                RETURNING id""", UUID.class, dataset);
        String insertCase = "INSERT INTO eval_agent_case (run_id, case_id, session_id, outcome, reason, model_calls, "
                + "tool_calls, tool_result_chars, records_returned, records_relevant) "
                + "VALUES (?, ?, ?, ?, ?, 1, 0, 0, '[]', '[]')";
        for (String[] refused : new String[][] {{"FAILED", null}, {"ANSWERED", "why"}, {"STOPPED", null}}) {
            assertThatThrownBy(() -> throwawayJdbc.update(insertCase, run, evalCase, session, refused[0], refused[1]))
                    .as(refused[0]).isInstanceOf(DataIntegrityViolationException.class);
        }
        throwawayJdbc.update(insertCase, run, evalCase, session, "ANSWERED", null);

        // The run outlives its agent; its sessions and case rows go with it, and the chat stays.
        throwawayJdbc.update("DELETE FROM agent WHERE id = ?", agent);
        assertThat(throwawayJdbc.queryForObject("SELECT agent_id FROM eval_run WHERE id = ?", UUID.class, run))
                .isEqualTo(agent);
        throwawayJdbc.update("DELETE FROM eval_run WHERE id = ?", run);
        assertThat(throwawayJdbc.queryForObject("SELECT count(*) FROM eval_agent_case", Long.class)).isZero();
        assertThat(throwawayJdbc.queryForList("SELECT id FROM chat_session", UUID.class)).containsExactly(chat);
    }

    // Migrating a database with runs (answer scoring, ADR 099): the runs are kept, unscored, and can be scored
    @Test
    void storedRunsAreKeptUnscoredAndAScoringKeepsItsRowsInCheck() {
        Flyway.configure().configuration(flyway().getConfiguration()).target("19").load().migrate();
        UUID agent = insertAgent();
        UUID dataset = throwawayJdbc.queryForObject(
                "INSERT INTO eval_dataset (name, source) VALUES ('kept', 'MANUAL') RETURNING id", UUID.class);
        UUID run = throwawayJdbc.queryForObject("""
                INSERT INTO eval_run (dataset_id, kind, agent_id, agent, strategies, k_values, filters, status,
                                      cases_total, finished_at)
                VALUES (?, 'AGENTIC', ?, '{}', '["agentic"]', '[3]', '{}', 'COMPLETED', 1, now()) RETURNING id""",
                UUID.class, dataset, agent);
        UUID evalCase = throwawayJdbc.queryForObject("""
                INSERT INTO eval_case (dataset_id, external_id, question, question_type, difficulty, split,
                                       alignment_status, source)
                VALUES (?, 'Q-1', 'q', 'MULTI_HOP', 1, 'DEV', 'ALIGNED', 'MANUAL') RETURNING id""", UUID.class, dataset);
        throwawayJdbc.update("INSERT INTO eval_agent_case (run_id, case_id, outcome, model_calls, tool_calls, "
                + "tool_result_chars, records_returned, records_relevant) VALUES (?, ?, 'ANSWERED', 1, 0, 0, '[]', '[]')",
                run, evalCase);

        Flyway.configure().configuration(flyway().getConfiguration()).target("20").load().migrate();

        assertThat(throwawayJdbc.queryForObject("SELECT status FROM eval_run WHERE id = ?", String.class, run))
                .isEqualTo("COMPLETED");
        assertThat(throwawayJdbc.queryForObject("SELECT count(*) FROM eval_scoring", Long.class)).isZero();

        String insertScoring = "INSERT INTO eval_scoring (run_id, status, reason, cases_total, finished_at) "
                + "VALUES (?, ?, ?, 1, %s) RETURNING id";
        for (Object[] refused : new Object[][] {{"FAILED", null, "now()"}, {"COMPLETED", "why", "now()"},
                {"RUNNING", null, "now()"}, {"DONE", null, "now()"}}) {
            assertThatThrownBy(() -> throwawayJdbc.queryForObject(insertScoring.formatted(refused[2]), UUID.class, run,
                    refused[0], refused[1])).as(refused[0].toString()).isInstanceOf(DataIntegrityViolationException.class);
        }
        UUID scoring = throwawayJdbc.queryForObject(insertScoring.formatted("NULL"), UUID.class, run, "RUNNING", null);
        assertThatThrownBy(() -> throwawayJdbc.queryForObject(insertScoring.formatted("NULL"), UUID.class, run,
                "RUNNING", null)).as("a second RUNNING").isInstanceOf(DataIntegrityViolationException.class);
        String insertScore = "INSERT INTO eval_answer_score (scoring_id, case_id, answered, judged_by, claims, "
                + "faithfulness, tools_used, steps, calls_wasted) "
                + "VALUES (?, ?, ?, ?, ?::jsonb, ?::jsonb, '{}', '{}', '{}')";
        Object[][] refusedScores = {
                {false, "judge", "[]", null},                                  // a judged case without an answer
                {true, "judge", null, null},                                   // judged without claims
                {true, null, "[]", null},                                      // claims before a judge
                {true, null, null, "{\"total\": 1, \"counted\": 1}"}};     // a score before a judge
        for (Object[] refused : refusedScores) {
            assertThatThrownBy(() -> throwawayJdbc.update(insertScore, scoring, evalCase, refused[0], refused[1],
                    refused[2], refused[3])).as(String.valueOf(refused[1]) + refused[2] + refused[3])
                    .isInstanceOf(DataIntegrityViolationException.class);
        }
        throwawayJdbc.update(insertScore, scoring, evalCase, true, null, null, null);

        String insertVerdict = "INSERT INTO eval_verdict (scoring_id, case_id, kind, position, judge_verdict, "
                + "judge_reason, overlap, verdict, reason, decided_by) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        Object[][] refusedVerdicts = {
                {"REQUIRED", 0, true, "r", null, null, null, null},            // a required statement without overlap
                {"FORBIDDEN", 0, true, "r", false, null, null, null},          // overlap on a forbidden one
                {"REQUIRED", 0, true, "r", true, true, "r", null},             // a verdict nobody decided
                {"REQUIRED", 0, true, null, true, null, null, null},           // the judge's verdict without a reason
                {"REQUIRED", 0, null, null, true, true, "r", "judge"},         // settled before the judge
                {"FORBIDDEN", 0, true, "r", null, false, null, "judge"},       // settled without a reason
                {"FAITHFULNESS", 0, null, null, null, null, null, null},       // no longer a kind
                {"FORBIDDEN", -1, null, null, null, null, null, null}};
        for (Object[] refused : refusedVerdicts) {
            assertThatThrownBy(() -> throwawayJdbc.update(insertVerdict, scoring, evalCase, refused[0], refused[1],
                    refused[2], refused[3], refused[4], refused[5], refused[6], refused[7])).as(refused[0].toString())
                    .isInstanceOf(DataIntegrityViolationException.class);
        }
        throwawayJdbc.update(insertVerdict, scoring, evalCase, "REQUIRED", 0, null, null, true, null, null, null);
        throwawayJdbc.update(insertVerdict, scoring, evalCase, "REQUIRED", 1, true, "r", false, null, null, null);
        throwawayJdbc.update(insertVerdict, scoring, evalCase, "FORBIDDEN", 0, false, "r", null, false, "r",
                "judge");
        assertThatThrownBy(() -> throwawayJdbc.update(insertVerdict, scoring, evalCase, "REQUIRED", 0, null, null,
                true, null, null, null)).as("the same statement twice")
                .isInstanceOf(DataIntegrityViolationException.class);

        // A scoring goes with its run, and its rows with it.
        throwawayJdbc.update("DELETE FROM eval_run WHERE id = ?", run);
        for (String table : List.of("eval_scoring", "eval_answer_score", "eval_verdict")) {
            assertThat(throwawayJdbc.queryForObject("SELECT count(*) FROM " + table, Long.class)).as(table).isZero();
        }
    }

    // Scenario: A run from Phase 18 (agent runs, ADR 100)
    @Test
    void storedAgenticRunsBecomeAgentRunsAndAnAnswerMayHaveNoTrajectory() {
        Flyway.configure().configuration(flyway().getConfiguration()).target("20").load().migrate();
        UUID agent = insertAgent();
        UUID dataset = throwawayJdbc.queryForObject(
                "INSERT INTO eval_dataset (name, source) VALUES ('kept', 'MANUAL') RETURNING id", UUID.class);
        UUID retrieval = throwawayJdbc.queryForObject("""
                INSERT INTO eval_run (dataset_id, strategies, k_values, filters, status, cases_total, finished_at)
                VALUES (?, '["naive"]', '[3]', '{}', 'COMPLETED', 1, now()) RETURNING id""", UUID.class, dataset);
        UUID run = throwawayJdbc.queryForObject("""
                INSERT INTO eval_run (dataset_id, kind, agent_id, agent, strategies, k_values, filters, status,
                                      cases_total, finished_at)
                VALUES (?, 'AGENTIC', ?, '{}', '["agentic"]', '[3]', '{}', 'COMPLETED', 1, now()) RETURNING id""",
                UUID.class, dataset, agent);
        UUID evalCase = throwawayJdbc.queryForObject("""
                INSERT INTO eval_case (dataset_id, external_id, question, question_type, difficulty, split,
                                       alignment_status, source)
                VALUES (?, 'Q-1', 'q', 'MULTI_HOP', 1, 'DEV', 'ALIGNED', 'MANUAL') RETURNING id""", UUID.class, dataset);
        throwawayJdbc.update("INSERT INTO eval_result (run_id, case_id, strategy, retrieved, relevant) "
                + "VALUES (?, ?, 'agentic', '[]', '[]')", run, evalCase);
        throwawayJdbc.update("INSERT INTO eval_agent_case (run_id, case_id, outcome, model_calls, tool_calls, "
                + "tool_result_chars, records_returned, records_relevant) VALUES (?, ?, 'ANSWERED', 1, 0, 0, '[]', '[]')",
                run, evalCase);
        UUID scoring = throwawayJdbc.queryForObject("INSERT INTO eval_scoring (run_id, status, cases_total, "
                + "finished_at) VALUES (?, 'COMPLETED', 1, now()) RETURNING id", UUID.class, run);
        throwawayJdbc.update("INSERT INTO eval_answer_score (scoring_id, case_id, answered, tools_used, steps, "
                + "calls_wasted) VALUES (?, ?, true, '{}', '{}', '{}')", scoring, evalCase);
        throwawayJdbc.update("INSERT INTO eval_verdict (scoring_id, case_id, kind, position) "
                + "VALUES (?, ?, 'FORBIDDEN', 0)", scoring, evalCase);

        flyway().migrate();

        assertThat(throwawayJdbc.queryForObject("SELECT kind FROM eval_run WHERE id = ?", String.class, run))
                .isEqualTo("AGENT");
        assertThat(throwawayJdbc.queryForObject("SELECT kind FROM eval_run WHERE id = ?", String.class, retrieval))
                .isEqualTo("RETRIEVAL");
        assertThat(throwawayJdbc.queryForObject("SELECT turns FROM eval_agent_case WHERE run_id = ?", Integer.class,
                run)).isZero();

        String insertRun = "INSERT INTO eval_run (dataset_id, kind, agent_id, agent, strategies, k_values, "
                + "filters, status, cases_total) VALUES (?, ?, ?, ?::jsonb, '[]', '[]', '{}', 'RUNNING', 1)";
        Object[][] refusedRuns = {
                {"AGENTIC", agent, "{}"},                                      // the old kind
                {"AGENT", null, null}};                                        // an agent run without its agent
        for (Object[] refused : refusedRuns) {
            assertThatThrownBy(() -> throwawayJdbc.update(insertRun, dataset, refused[0], refused[1], refused[2]))
                    .as(refused[0] + " " + refused[1]).isInstanceOf(DataIntegrityViolationException.class);
        }
        throwawayJdbc.update("DELETE FROM eval_agent_case WHERE run_id = ?", run);
        assertThatThrownBy(() -> throwawayJdbc.update("INSERT INTO eval_agent_case (run_id, case_id, turns, outcome, "
                + "model_calls, tool_calls, tool_result_chars, records_returned, records_relevant) "
                + "VALUES (?, ?, -1, 'ANSWERED', 1, 0, 0, '[]', '[]')", run, evalCase))
                .as("negative turns").isInstanceOf(DataIntegrityViolationException.class);

        // A Naive or Hybrid answer has no trajectory, but never part of one.
        throwawayJdbc.update("DELETE FROM eval_answer_score WHERE scoring_id = ?", scoring);
        String insertScore = "INSERT INTO eval_answer_score (scoring_id, case_id, answered, tools_used, steps, "
                + "calls_wasted) VALUES (?, ?, true, ?::jsonb, ?::jsonb, ?::jsonb)";
        assertThatThrownBy(() -> throwawayJdbc.update(insertScore, scoring, evalCase, "{}", null, null))
                .as("part of a trajectory").isInstanceOf(DataIntegrityViolationException.class);
        throwawayJdbc.update(insertScore, scoring, evalCase, null, null, null);
    }

    // Scenario: Upgrading a database with chats (retrieval-log)
    @Test
    void aDatabaseWithChatsGainsAnEmptyRetrievalLogAndKeepsItsChats() {
        buildAsVersion1DidWithDbInit(V1_SCRIPTS);
        UUID session = throwawayJdbc.queryForObject(
                "INSERT INTO chat_session (agent_id, title) VALUES (?, 'kept') RETURNING id", UUID.class, insertAgent());
        UUID message = throwawayJdbc.queryForObject(
                "INSERT INTO chat_message (session_id, role, content) VALUES (?, 'user', 'kept') RETURNING id",
                UUID.class, session);

        flyway().migrate();

        assertThat(tableExists("retrieval_log")).isTrue();
        assertThat(throwawayJdbc.queryForObject("SELECT count(*) FROM retrieval_log", Long.class)).isZero();
        assertThat(throwawayJdbc.queryForObject(
                "SELECT title FROM chat_session WHERE id = ?", String.class, session)).isEqualTo("kept");
        assertThat(throwawayJdbc.queryForObject(
                "SELECT content FROM chat_message WHERE id = ?", String.class, message)).isEqualTo("kept");
    }

    // Scenario: An earlier document survives the migration (document-ingestion, ADR 075; searching it: ADR 078)
    @Test
    void anEarlierDocumentAndItsChunksAreKeptWithoutFrontMatter() {
        buildAsVersion1DidWithDbInit(V1_SCRIPTS);
        UUID knowledgeBase = throwawayJdbc.queryForObject(
                "INSERT INTO knowledge_base (name) VALUES ('kept') RETURNING id", UUID.class);
        UUID document = throwawayJdbc.queryForObject(
                "INSERT INTO document (kb_id, name, metadata) VALUES (?, 'guide.md', '{\"filePath\": \"kept.md\"}') "
                        + "RETURNING id", UUID.class, knowledgeBase);
        UUID chunk = throwawayJdbc.queryForObject(
                "INSERT INTO chunk_bge_m3 (kb_id, doc_id, title, content, embedding) "
                        + "VALUES (?, ?, 'Intro', 'kept', ?::vector) RETURNING id",
                UUID.class, knowledgeBase, document, unitVector(0));

        flyway().migrate();

        Map<String, Object> documentRow = throwawayJdbc.queryForMap(
                "SELECT name, metadata->>'filePath' AS path, source_metadata FROM document WHERE id = ?", document);
        assertThat(documentRow).containsEntry("name", "guide.md")
                .containsEntry("path", "kept.md")
                .containsEntry("source_metadata", null);
        Map<String, Object> chunkRow = throwawayJdbc.queryForMap(
                "SELECT title, content, section_no, heading_path FROM chunk_bge_m3 WHERE id = ?", chunk);
        assertThat(chunkRow).containsEntry("title", "Intro")
                .containsEntry("content", "kept")
                .containsEntry("section_no", null)
                .containsEntry("heading_path", null);
    }

    // Scenarios: An earlier knowledge base is kept but not searched (its data half); An earlier empty knowledge
    // base works at once (no identity, so its first upload records one). ADR 078
    @Test
    void knowledgeBasesKeepTheirDataAndGetNoEmbeddingIdentity() {
        Flyway.configure().configuration(flyway().getConfiguration()).target("8").load().migrate();
        UUID withChunks = throwawayJdbc.queryForObject(
                "INSERT INTO knowledge_base (name, updated_at) VALUES ('kept', TIMESTAMP '2026-11-01 10:00:00') "
                        + "RETURNING id", UUID.class);
        UUID document = throwawayJdbc.queryForObject(
                "INSERT INTO document (kb_id, name) VALUES (?, 'guide.md') RETURNING id", UUID.class, withChunks);
        UUID chunk = throwawayJdbc.queryForObject(
                "INSERT INTO chunk_bge_m3 (kb_id, doc_id, title, content, embedding) "
                        + "VALUES (?, ?, 'Intro', 'kept', ?::vector) RETURNING id",
                UUID.class, withChunks, document, unitVector(0));
        UUID empty = throwawayJdbc.queryForObject(
                "INSERT INTO knowledge_base (name) VALUES ('empty') RETURNING id", UUID.class);

        flyway().migrate();

        for (UUID knowledgeBase : List.of(withChunks, empty)) {
            assertThat(throwawayJdbc.queryForMap("""
                    SELECT embedding_provider, embedding_model, embedding_digest, embedding_dimensions, embedding_input
                    FROM knowledge_base WHERE id = ?""", knowledgeBase)).allSatisfy((column, value) ->
                    assertThat(value).as(column).isNull());
        }
        assertThat(throwawayJdbc.queryForMap(
                "SELECT name, updated_at::text AS updated FROM knowledge_base WHERE id = ?", withChunks))
                .containsEntry("name", "kept").containsEntry("updated", "2026-11-01 10:00:00");
        assertThat(throwawayJdbc.queryForObject(
                "SELECT content FROM chunk_bge_m3 WHERE id = ? AND doc_id = ?", String.class, chunk, document))
                .isEqualTo("kept");
    }

    // Scenario: A new database gets the index (ADR 085)
    @Test
    void theMigrationsCreateTheKeywordIndexOnTheIcuTokenizer() {
        flyway().migrate();

        assertThat(throwawayJdbc.queryForObject(
                "SELECT count(*) FROM pg_extension WHERE extname = 'pg_search'", Long.class)).isOne();
        assertThat(throwawayJdbc.queryForObject("""
                SELECT am.amname FROM pg_class i JOIN pg_am am ON am.oid = i.relam
                WHERE i.relname = 'chunk_bge_m3_bm25'""", String.class)).isEqualTo("bm25");
        assertTheKeywordIndexIsTheSame();
    }

    // Scenario: A database without the extension gets it (a volume moved from the previous image, ADR 084)
    @Test
    void aDatabaseWithoutPgSearchGetsItAndItsStoredSectionsAreFound() {
        Flyway.configure().configuration(flyway().getConfiguration()).target("10").load().migrate();
        throwawayJdbc.execute("DROP EXTENSION IF EXISTS pg_search CASCADE");
        UUID knowledgeBase = throwawayJdbc.queryForObject(
                "INSERT INTO knowledge_base (name) VALUES ('kept') RETURNING id", UUID.class);
        UUID document = throwawayJdbc.queryForObject(
                "INSERT INTO document (kb_id, name) VALUES (?, 'guide.md') RETURNING id", UUID.class, knowledgeBase);
        UUID chunk = throwawayJdbc.queryForObject(
                "INSERT INTO chunk_bge_m3 (kb_id, doc_id, title, content, embedding) "
                        + "VALUES (?, ?, '说明', '退款失败时请检查订单状态', ?::vector) RETURNING id",
                UUID.class, knowledgeBase, document, unitVector(0));

        flyway().migrate();

        assertThat(throwawayJdbc.queryForObject(
                "SELECT count(*) FROM pg_extension WHERE extname = 'pg_search'", Long.class)).isOne();
        assertThat(throwawayJdbc.queryForList(
                "SELECT id FROM chunk_bge_m3 WHERE content ||| ? AND kb_id = ?", UUID.class, "退款", knowledgeBase))
                .containsExactly(chunk);
        assertTheKeywordIndexIsTheSame();
    }

    // Scenario: No approximate index exists (ADR 088): a new database
    @Test
    void aNewDatabaseHasNoIndexOnTheEmbeddings() {
        flyway().migrate();

        assertThat(indexesOnTheEmbeddings()).isEmpty();
    }

    // Scenario: No approximate index exists (ADR 088): an existing database
    @Test
    void anExistingDatabaseLosesTheVectorIndexAndKeepsItsChunks() {
        Flyway.configure().configuration(flyway().getConfiguration()).target("11").load().migrate();
        assertThat(indexesOnTheEmbeddings()).containsExactly("chunk_bge_m3_embedding_idx");
        UUID knowledgeBase = throwawayJdbc.queryForObject(
                "INSERT INTO knowledge_base (name) VALUES ('kept') RETURNING id", UUID.class);
        UUID document = throwawayJdbc.queryForObject(
                "INSERT INTO document (kb_id, name) VALUES (?, 'guide.md') RETURNING id", UUID.class, knowledgeBase);
        throwawayJdbc.update(
                "INSERT INTO chunk_bge_m3 (kb_id, doc_id, title, content, embedding) VALUES (?, ?, 'Intro', 'kept', ?::vector)",
                knowledgeBase, document, unitVector(0));
        String wholeRows = "SELECT c::text FROM chunk_bge_m3 c";
        List<String> before = throwawayJdbc.queryForList(wholeRows, String.class);

        flyway().migrate();

        assertThat(indexesOnTheEmbeddings()).isEmpty();
        assertThat(throwawayJdbc.queryForList(wholeRows, String.class)).hasSize(1).isEqualTo(before);
    }

    // V12 on a database whose vector index someone already dropped (ADR 088)
    @Test
    void anExistingDatabaseAlreadyWithoutTheVectorIndexIsMigrated() {
        Flyway.configure().configuration(flyway().getConfiguration()).target("11").load().migrate();
        throwawayJdbc.execute("DROP INDEX chunk_bge_m3_embedding_idx");

        flyway().migrate();

        assertThat(flyway().info().pending()).isEmpty();
        assertThat(indexesOnTheEmbeddings()).isEmpty();
    }

    // A database with an imported dataset gains empty run tables and keeps its datasets and cases (ADR 079)
    @Test
    void datasetsAndCasesAreKeptAndNoRunIsRecorded() {
        Flyway.configure().configuration(flyway().getConfiguration()).target("9").load().migrate();
        UUID dataset = throwawayJdbc.queryForObject("""
                INSERT INTO eval_dataset (name, source, release_id, manifest_sha256)
                VALUES ('kept', 'BENCHMARK', 'release-a', 'sha-a') RETURNING id""", UUID.class);
        UUID kase = throwawayJdbc.queryForObject("""
                INSERT INTO eval_case (dataset_id, external_id, question, question_type, difficulty, split,
                                       expected_evidence, alignment_status, source)
                VALUES (?, 'Q-1', 'kept', 'MULTI_HOP', 3, 'TEST', '{"documents": [], "records": ["r"]}',
                        'PARTIAL', 'BENCHMARK') RETURNING id""", UUID.class, dataset);
        String caseBefore = throwawayJdbc.queryForObject(
                "SELECT row_to_json(c)::text FROM eval_case c WHERE id = ?", String.class, kase);

        flyway().migrate();

        assertThat(tableExists("eval_run")).isTrue();
        assertThat(tableExists("eval_result")).isTrue();
        assertThat(throwawayJdbc.queryForObject("SELECT count(*) FROM eval_run", Long.class)).isZero();
        assertThat(throwawayJdbc.queryForObject("SELECT count(*) FROM eval_result", Long.class)).isZero();
        assertThat(throwawayJdbc.queryForMap(
                "SELECT name, release_id, manifest_sha256 FROM eval_dataset WHERE id = ?", dataset))
                .containsEntry("name", "kept").containsEntry("release_id", "release-a")
                .containsEntry("manifest_sha256", "sha-a");
        assertThat(throwawayJdbc.queryForObject(
                "SELECT row_to_json(c)::text FROM eval_case c WHERE id = ?", String.class, kase)).isEqualTo(caseBefore);
    }

    // Scenario: A run from before settings were recorded (ADR 089; reading it: EvalRunServiceTest)
    @Test
    void anEarlierRunIsKeptWithoutStrategySettings() {
        Flyway.configure().configuration(flyway().getConfiguration()).target("12").load().migrate();
        throwawayJdbc.execute("""
                WITH dataset AS (INSERT INTO eval_dataset (name, source) VALUES ('kept', 'MANUAL') RETURNING id)
                INSERT INTO eval_run (dataset_id, strategies, k_values, filters, status, cases_total, cases_done,
                                      finished_at)
                SELECT id, '["hybrid"]', '[3]', '{}', 'COMPLETED', 1, 1, now() FROM dataset""");
        String before = throwawayJdbc.queryForObject("SELECT to_jsonb(r)::text FROM eval_run r", String.class);

        flyway().migrate();

        assertThat(throwawayJdbc.queryForObject(
                "SELECT (to_jsonb(r) - '{strategy_settings,kind,agent_id,agent}'::text[])::text FROM eval_run r", String.class)).isEqualTo(before);
        assertThat(throwawayJdbc.queryForObject("SELECT strategy_settings FROM eval_run", String.class)).isNull();
    }

    // Scenario: An agent stored on the old DeepSeek name (ADR 100)
    @Test
    void agentsOnDeepSeekChatMoveToDeepSeekFlashAndNothingElseChanges() {
        Flyway.configure().configuration(flyway().getConfiguration()).target("21").load().migrate();
        String at = "TIMESTAMP '2026-11-01 10:00:00'";
        UUID deepSeek = insertAgentWithOptions("{\"temperature\": 0.3}", at);
        UUID qwen = throwawayJdbc.queryForObject("INSERT INTO agent (name, model, created_at, updated_at) "
                + "VALUES ('other', 'qwen3.8-flash', " + at + ", " + at + ") RETURNING id", UUID.class);
        UUID dataset = throwawayJdbc.queryForObject(
                "INSERT INTO eval_dataset (name, source) VALUES ('kept', 'MANUAL') RETURNING id", UUID.class);
        UUID run = throwawayJdbc.queryForObject("""
                INSERT INTO eval_run (dataset_id, kind, agent_id, agent, strategies, k_values, filters, status,
                                      cases_total, finished_at)
                VALUES (?, 'AGENT', ?, '{"model": "deepseek-chat"}', '["agentic"]', '[3]', '{}', 'COMPLETED', 1,
                        now()) RETURNING id""", UUID.class, dataset, deepSeek);

        flyway().migrate();

        String row = "SELECT model || ' ' || updated_at::text FROM agent WHERE id = ?";
        assertThat(throwawayJdbc.queryForObject(row, String.class, deepSeek))
                .isEqualTo("deepseek-flash 2026-11-01 10:00:00");
        assertThat(throwawayJdbc.queryForObject(row, String.class, qwen))
                .isEqualTo("qwen3.8-flash 2026-11-01 10:00:00");
        assertThat(throwawayJdbc.queryForObject("SELECT agent->>'model' FROM eval_run WHERE id = ?", String.class,
                run)).as("the run's snapshot keeps the name it was asked under").isEqualTo("deepseek-chat");
    }

    // Scenario: Messages stored before numbering (ADR 103)
    @Test
    void storedMessagesAreNumberedPerSessionInTheOrderTheyWereSaved() {
        Flyway.configure().configuration(flyway().getConfiguration()).target("23").load().migrate();
        UUID agent = insertAgent();
        String session = "INSERT INTO chat_session (agent_id, title) VALUES (?, 'kept') RETURNING id";
        UUID first = throwawayJdbc.queryForObject(session, UUID.class, agent);
        UUID second = throwawayJdbc.queryForObject(session, UUID.class, agent);
        UUID empty = throwawayJdbc.queryForObject(session, UUID.class, agent);
        String message = "INSERT INTO chat_message (session_id, role, content, created_at) "
                + "VALUES (?, 'user', ?, TIMESTAMP '2026-11-01 10:00:00' + make_interval(secs => ?))";
        throwawayJdbc.update(message, first, "b", 2);
        throwawayJdbc.update(message, second, "x", 1);
        throwawayJdbc.update(message, first, "a", 1);
        throwawayJdbc.update(message, first, "c", 3);

        flyway().migrate();

        assertThat(throwawayJdbc.queryForList("SELECT content || seq FROM chat_message WHERE session_id = ? "
                + "ORDER BY seq", String.class, first)).containsExactly("a1", "b2", "c3");
        String lastSeq = "SELECT last_seq FROM chat_session WHERE id = ?";
        assertThat(throwawayJdbc.queryForObject(lastSeq, Long.class, first)).isEqualTo(3);
        assertThat(throwawayJdbc.queryForObject(lastSeq, Long.class, second)).isEqualTo(1);
        assertThat(throwawayJdbc.queryForObject(lastSeq, Long.class, empty)).isZero();
        Long next = throwawayJdbc.queryForObject("INSERT INTO chat_message (session_id, role, content) "
                + "VALUES (?, 'assistant', 'd') RETURNING seq", Long.class, first);
        assertThat(next).as("the next save takes the number after the stored ones").isEqualTo(4);
        assertThatThrownBy(() -> throwawayJdbc.update("UPDATE chat_message SET seq = 1 WHERE session_id = ? "
                + "AND content = 'c'", first)).as("a number is unique in its session")
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    // Scenarios: An agent at the old edges; An agent within range (ADR 076)
    @Test
    void storedChatOptionsMoveIntoTheNarrowerRangesAndNothingElseChanges() {
        Flyway.configure().configuration(flyway().getConfiguration()).target("6").load().migrate();
        String at = "TIMESTAMP '2026-11-01 10:00:00'";
        UUID edges = insertAgentWithOptions("{\"temperature\": 2, \"topP\": 0, \"messageLength\": 30}", at);
        UUID topOnly = insertAgentWithOptions("{\"temperature\": 2.0, \"topP\": 0.5, \"messageLength\": 10}", at);
        UUID beyond = insertAgentWithOptions("{\"temperature\": 2.5, \"topP\": -0.1, \"messageLength\": 20}", at);
        UUID topPOnly = insertAgentWithOptions("{\"temperature\": 0.3, \"topP\": 0, \"messageLength\": 15}", at);
        UUID inRange = insertAgentWithOptions("{\"temperature\": 0.7, \"topP\": 1.0, \"messageLength\": 10}", at);
        String inRangeBefore = chatOptions(inRange);

        flyway().migrate();

        assertThat(chatOption(edges, "temperature")).isEqualTo(1.9);
        assertThat(chatOption(edges, "topP")).isEqualTo(0.05);
        assertThat(chatOption(edges, "messageLength")).isEqualTo(30.0);
        assertThat(chatOption(topOnly, "temperature")).isEqualTo(1.9);
        assertThat(chatOption(topOnly, "topP")).isEqualTo(0.5);
        assertThat(chatOption(topOnly, "messageLength")).isEqualTo(10.0);
        // "2 or more" and "0 or less", not only the old bounds themselves.
        assertThat(chatOption(beyond, "temperature")).isEqualTo(1.9);
        assertThat(chatOption(beyond, "topP")).isEqualTo(0.05);
        assertThat(chatOption(beyond, "messageLength")).isEqualTo(20.0);
        assertThat(chatOption(topPOnly, "temperature")).isEqualTo(0.3);
        assertThat(chatOption(topPOnly, "topP")).isEqualTo(0.05);
        assertThat(chatOption(topPOnly, "messageLength")).isEqualTo(15.0);
        assertThat(chatOptions(inRange)).isEqualTo(inRangeBefore);
        for (UUID agent : List.of(edges, topOnly, beyond, topPOnly, inRange)) {
            Map<String, Object> row = throwawayJdbc.queryForMap(
                    "SELECT name, model, updated_at::text AS updated FROM agent WHERE id = ?", agent);
            assertThat(row).containsEntry("name", "kept")
                    .containsEntry("model", "deepseek-flash")
                    .containsEntry("updated", "2026-11-01 10:00:00");
        }
    }

    @Test
    void aPartlyCreatedV1DatabaseIsNotBaselined() {
        buildAsVersion1DidWithDbInit(V1_SCRIPTS[0]);

        assertThatThrownBy(() -> flyway().migrate())
                .isInstanceOf(FlywayException.class)
                .hasMessageContaining("lacks the end of V2");
        assertThat(historyRows()).isZero();
    }

    @Test
    void aV1DatabaseWithoutItsSeedRowsIsNotBaselined() {
        buildAsVersion1DidWithDbInit(V1_SCRIPTS[0], V1_SCRIPTS[1]);

        assertThatThrownBy(() -> flyway().migrate())
                .isInstanceOf(FlywayException.class)
                .hasMessageContaining("lacks the end of V3 (rows in t_system_kv)");
        assertThat(historyRows()).isZero();
    }

    @Test
    void aV1DatabaseMissingItsLastTableIsNotBaselined() {
        buildAsVersion1DidWithDbInit(V1_SCRIPTS);
        throwawayJdbc.execute("DROP TABLE t_system_kv");

        assertThatThrownBy(() -> flyway().migrate())
                .isInstanceOf(FlywayException.class)
                .hasMessageContaining("lacks the table V3 seeds (t_system_kv)");
        assertThat(historyRows()).isZero();
    }

    @Test
    void aDatabaseOfSomethingElseIsNotBaselined() {
        throwawayJdbc.execute("CREATE TABLE unrelated (id INT)");

        assertThatThrownBy(() -> flyway().migrate())
                .isInstanceOf(FlywayException.class)
                .hasMessageContaining("lacks the end of V1");
        assertThat(historyRows()).isZero();
    }

    @Test
    void aFailingMigrationStopsStartupAndIsNotRecorded() {
        Flyway withFailingMigration = flyway("classpath:db/test-migration-failing");

        assertThatThrownBy(withFailingMigration::migrate)
                .isInstanceOf(FlywayException.class)
                .hasMessageContaining("V9999__fails_on_purpose.sql");
        assertThat(throwawayJdbc.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE version = '9999' AND success", Long.class)).isZero();
        assertThat(tableExists("migration_probe")).as("the failed migration's work is rolled back").isFalse();
        assertThat(versionsOf(flyway().info().applied())).isEqualTo(versionsOf(flyway().info().all()));
    }

    @Test
    void aMisnamedMigrationStopsStartup() {
        Flyway withMisnamedMigration = flyway("classpath:db/test-migration-misnamed");

        assertThatThrownBy(withMisnamedMigration::migrate)
                .isInstanceOf(FlywayException.class)
                .hasMessageContaining("V9998_missing_separator.sql");
    }

    @Test
    void anEditedAppliedMigrationStopsStartup() {
        flyway().migrate();
        throwawayJdbc.update("UPDATE flyway_schema_history SET checksum = checksum + 1 WHERE version = '1'");

        assertThatThrownBy(() -> flyway().migrate())
                .isInstanceOf(FlywayValidateException.class)
                .hasMessageContaining("checksum mismatch for migration version 1");
    }

    @Test
    void cleaningTheDatabaseIsRefused() {
        flyway().migrate();

        assertThatThrownBy(() -> flyway().clean())
                .isInstanceOf(FlywayException.class)
                .hasMessageContaining("disabled");
        assertThat(tableExists("agent")).isTrue();
    }

    /** Every path to the latest version ends with this one BM25 index (V11, ADR 085). */
    private void assertTheKeywordIndexIsTheSame() {
        assertThat(throwawayJdbc.queryForObject("SELECT pg_get_indexdef('chunk_bge_m3_bm25'::regclass)", String.class))
                .isEqualTo("CREATE INDEX chunk_bge_m3_bm25 ON public.chunk_bge_m3 USING bm25 "
                        + "(id, kb_id, doc_id, ((title)::pdb.icu), ((content)::pdb.icu))");
    }

    /** The names of every index that uses the embeddings, whatever its kind. */
    private List<String> indexesOnTheEmbeddings() {
        return throwawayJdbc.queryForList("""
                SELECT indexname FROM pg_indexes
                WHERE tablename = 'chunk_bge_m3' AND indexdef LIKE '%(%embedding%'""", String.class);
    }

    /** The application's Flyway settings, pointed at the throwaway database, with any extra script locations. */
    private Flyway flyway(String... extraLocations) {
        String[] locations = Stream.concat(
                        Arrays.stream(applicationFlyway.getConfiguration().getLocations()).map(Object::toString),
                        Arrays.stream(extraLocations))
                .toArray(String[]::new);
        return Flyway.configure()
                .configuration(applicationFlyway.getConfiguration())
                .dataSource(throwaway)
                .locations(locations)
                .load();
    }

    /** What v1's db/init did on an empty volume: its scripts run as plain SQL, with no migration history. */
    private void buildAsVersion1DidWithDbInit(String... scripts) {
        ResourceDatabasePopulator populator = new ResourceDatabasePopulator();
        for (String script : scripts) {
            populator.addScript(new ClassPathResource(script));
        }
        populator.execute(throwaway);
    }

    private UUID insertAgent() {
        return throwawayJdbc.queryForObject(
                "INSERT INTO agent (name, model) VALUES ('kept', 'deepseek-chat') RETURNING id", UUID.class);
    }

    private UUID insertAgentWithOptions(String chatOptions, String updatedAt) {
        return throwawayJdbc.queryForObject("INSERT INTO agent (name, model, chat_options, created_at, updated_at) "
                + "VALUES ('kept', 'deepseek-chat', ?::jsonb, " + updatedAt + ", " + updatedAt + ") RETURNING id",
                UUID.class, chatOptions);
    }

    private String chatOptions(UUID agent) {
        return throwawayJdbc.queryForObject("SELECT chat_options::text FROM agent WHERE id = ?", String.class, agent);
    }

    private Double chatOption(UUID agent, String name) {
        return throwawayJdbc.queryForObject("SELECT (chat_options->>?)::float8 FROM agent WHERE id = ?",
                Double.class, name, agent);
    }

    /** A 1024-dimension pgvector literal with 1 at the given dimension and 0 elsewhere. */
    private static String unitVector(int dimension) {
        String[] values = new String[1024];
        Arrays.fill(values, "0");
        values[dimension] = "1";
        return "[" + String.join(",", values) + "]";
    }

    private String agentName(UUID agent) {
        return throwawayJdbc.queryForObject("SELECT name FROM agent WHERE id = ?", String.class, agent);
    }

    private boolean tableExists(String table) {
        return Boolean.TRUE.equals(throwawayJdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM information_schema.tables WHERE table_schema = 'public' AND table_name = ?)",
                Boolean.class, table));
    }

    /** Rows in the migration history, 0 when Flyway did not create the table. */
    private long historyRows() {
        if (!tableExists("flyway_schema_history")) {
            return 0;
        }
        return throwawayJdbc.queryForObject("SELECT count(*) FROM flyway_schema_history", Long.class);
    }

    private static List<String> versionsOf(MigrationInfo[] migrations) {
        return Arrays.stream(migrations)
                .map(MigrationInfo::getVersion)
                .map(Object::toString)
                .toList();
    }
}
