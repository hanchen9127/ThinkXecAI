package com.thinkxecai.mapper;

import com.thinkxecai.config.FixedEmbeddingIdentityConfig;
import com.thinkxecai.rag.embedding.EmbeddingIdentity;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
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

    /**
     * An embedding for rows whose vector a test does not care about, such as keyword-search tests. Rolled-back rows
     * stay in the vector index until a vacuum and count toward the scan budget of the vector tests' filtered
     * searches; a unit vector of -1/32 in every dimension is farther than any orthogonal vector from every query
     * with no negative entry (squared distance at least 2 + 2/32), so such rows are never scanned before the rows
     * those tests want.
     */
    protected static final float[] AWAY_FROM_EVERY_QUERY = awayFromEveryQuery();

    @Autowired
    protected JdbcTemplate jdbcTemplate;

    /**
     * A unit vector in {@code dimension} and the one after it: {@code away} 0 for a test's query, and the larger it is
     * (up to 1), the farther a section is from that query. Each test class uses dimensions of its own.
     */
    protected static float[] unitVector(int dimension, float away) {
        float[] vector = new float[1024];
        vector[dimension] = (float) Math.sqrt(1 - away * away);
        vector[dimension + 1] = away;
        return vector;
    }

    protected UUID insertAgent(String name) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO agent (name, model) VALUES (?, 'deepseek-chat') RETURNING id", UUID.class, name);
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

    protected UUID insertDocument(UUID kbId, String name) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO document (kb_id, name) VALUES (?, ?) RETURNING id", UUID.class, kbId, name);
    }

    protected int countRows(String table, String whereClause, Object... args) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM " + table + " WHERE " + whereClause, Integer.class, args);
        return count == null ? 0 : count;
    }

    private static float[] awayFromEveryQuery() {
        float[] embedding = new float[1024];
        Arrays.fill(embedding, -1f / 32);
        return embedding;
    }
}
