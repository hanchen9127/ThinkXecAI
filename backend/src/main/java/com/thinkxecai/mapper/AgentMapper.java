package com.thinkxecai.mapper;

import com.thinkxecai.model.entity.AgentEntity;
import com.thinkxecai.model.entity.AgentToolPackEntity;
import com.thinkxecai.model.entity.RagModeCountEntity;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

/**
 * SQL lives in resources/mapper/AgentMapper.xml. The JSONB columns (allowed_tools, allowed_kbs,
 * chat_options) travel as raw JSON text; AgentConverter parses them.
 */
public interface AgentMapper {

    /**
     * Fills in the database-generated id, createdAt, and updatedAt on {@code entity}. A null JSONB
     * field is left out of the INSERT, so the column default applies ([] / default chat options).
     */
    int insert(AgentEntity entity);

    AgentEntity selectById(@Param("id") UUID id);

    /** Locks the row against deletion and changes until the transaction ends (a reference check, ADR 037). */
    AgentEntity selectByIdForShare(@Param("id") UUID id);

    /** Locks the row for a read-merge-write update; a concurrent update waits (ADR 037). */
    AgentEntity selectByIdForUpdate(@Param("id") UUID id);

    /** Ordered by created_at DESC. */
    List<AgentEntity> listAll();

    /** PATCH semantics: only non-null fields change; updated_at is always set to now(). */
    int update(AgentEntity entity);

    /** Sessions of the deleted agent are kept with agent_id set to NULL (ON DELETE SET NULL). */
    int deleteById(@Param("id") UUID id);

    /**
     * Removes {@code kbId} from every agent's allowed_kbs and refreshes their updated_at. allowed_kbs
     * is a JSONB array without a foreign key, so deleting a knowledge base calls this in the same
     * transaction. Returns the number of agents changed.
     */
    int removeAllowedKb(@Param("kbId") UUID kbId);

    /** Each RAG mode name agents store, with how many store it (the startup check, ADR 071). */
    List<RagModeCountEntity> countByRagMode();

    /**
     * The rag_mode column default as PostgreSQL shows it, for example {@code 'NAIVE'::text}; null when the column
     * has none. The mode a new agent gets (ADR 071).
     */
    String selectRagModeColumnDefault();

    /** Every pack name an agent lists, by agent name. */
    List<AgentToolPackEntity> listAllowedToolPacks();

}
