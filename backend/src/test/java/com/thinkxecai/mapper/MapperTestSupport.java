package com.thinkxecai.mapper;

import com.thinkxecai.config.FixedEmbeddingIdentityConfig;
import com.thinkxecai.rag.embedding.EmbeddingIdentity;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Base class for mapper tests against the real PostgreSQL database.
 * <p>
 * Every test method runs in a transaction that is rolled back afterwards, so tests leave no rows
 * behind and do not see each other's data. All subclasses share one Spring context configuration,
 * so the context is started once per test run.
 * <p>
 * The {@code insert*} helpers create parent rows for foreign keys with plain SQL through
 * {@link JdbcTemplate}, not through other mappers: a test then depends only on the mapper it is
 * testing. JdbcTemplate and MyBatis join the same test transaction, so the mapper under test sees
 * these rows.
 */
@SpringBootTest
@Transactional
public abstract class MapperTestSupport {

    /** An embedding for rows whose vector a test does not care about, such as keyword-search tests. */
    protected static final float[] ANY_EMBEDDING = unitVector(0f);

    @Autowired
    protected JdbcTemplate jdbcTemplate;

    /**
     * A unit vector in the first two dimensions: {@code away} 0 for a test's query, and the larger it is
     * (up to 1), the farther a section is from that query.
     */
    protected static float[] unitVector(float away) {
        float[] vector = new float[1024];
        vector[0] = (float) Math.sqrt(1 - away * away);
        vector[1] = away;
        return vector;
    }

    /** A Naive agent, so a run needs no re-ranker. */
    protected UUID insertAgent(String name) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO agent (name, model, rag_mode) VALUES (?, 'deepseek-flash', 'NAIVE') RETURNING id",
                UUID.class, name);
    }

    protected UUID insertKnowledgeBase(String name) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO knowledge_base (name) VALUES (?) RETURNING id", UUID.class, name);
    }

    /**
     * Records the tests' fixed embedding identity on a knowledge base, as an upload does with its first chunks, for
     * tests that write chunks directly and then search them (ADR 078).
     */
    protected void recordTestIdentity(UUID kbId) {
        recordIdentity(kbId, FixedEmbeddingIdentityConfig.TEST_IDENTITY);
    }

    /** Records {@code identity} on a knowledge base, as if its chunks had been embedded with it. */
    protected void recordIdentity(UUID kbId, EmbeddingIdentity identity) {
        jdbcTemplate.update("""
                UPDATE knowledge_base SET embedding_provider = ?, embedding_model = ?, embedding_digest = ?,
                       embedding_dimensions = ?, embedding_input = ?
                WHERE id = ?""", identity.provider(), identity.model(), identity.digest(), identity.dimensions(),
                identity.input(), kbId);
    }

    /** {@code agentId} may be null: chat_session.agent_id is nullable (ON DELETE SET NULL). */
    protected UUID insertChatSession(UUID agentId, String title) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO chat_session (agent_id, title) VALUES (?, ?) RETURNING id", UUID.class, agentId, title);
    }

    /** A queued chat run for a user message, as a post through the API stores it (ADR 102). */
    protected void queueChatRun(UUID sessionId, UUID messageId) {
        jdbcTemplate.update("INSERT INTO chat_run (session_id, message_id, request_id) VALUES (?, ?, ?)",
                sessionId, messageId, UUID.randomUUID());
    }

    /** A chat run's status, outcome and steps, and whether it has its start and end times. */
    protected java.util.Map<String, Object> chatRun(UUID messageId) {
        return jdbcTemplate.queryForMap("SELECT status, outcome, steps, started_at IS NOT NULL AS started,"
                + " ended_at IS NOT NULL AS ended FROM chat_run WHERE message_id = ?", messageId);
    }

    /** A session of an evaluation run (ADR 097), with the finished Agentic run and dataset it belongs to. */
    protected UUID insertEvaluationSession(UUID agentId, String title) {
        return jdbcTemplate.queryForObject("""
                WITH dataset AS (INSERT INTO eval_dataset (name, source) VALUES ('evaluation session', 'MANUAL')
                                 RETURNING id),
                     run AS (INSERT INTO eval_run (dataset_id, kind, agent_id, agent, strategies, k_values, filters,
                                                   status, cases_total, finished_at)
                             SELECT id, 'AGENT', ?, '{}', '["agentic"]', '[3, 5, 10]', '{}', 'COMPLETED', 1, now()
                             FROM dataset RETURNING id)
                INSERT INTO chat_session (agent_id, title, eval_run_id) SELECT ?, ?, id FROM run RETURNING id""",
                UUID.class, agentId, agentId, title);
    }

    protected UUID insertDocument(UUID kbId, String name) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO document (kb_id, name) VALUES (?, ?) RETURNING id", UUID.class, kbId, name);
    }

    protected int countRows(String table, String whereClause, Object... args) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM " + table + " WHERE " + whereClause, Integer.class, args);
        return count == null ? 0 : count;
    }
}
