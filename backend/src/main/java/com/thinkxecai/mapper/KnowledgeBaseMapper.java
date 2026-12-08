package com.thinkxecai.mapper;

import com.thinkxecai.model.entity.KnowledgeBaseEntity;
import com.thinkxecai.model.entity.KnowledgeBaseIdentityEntity;
import com.thinkxecai.rag.embedding.EmbeddingIdentity;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

/** SQL lives in resources/mapper/KnowledgeBaseMapper.xml. */
public interface KnowledgeBaseMapper {

    /** Fills in the database-generated id, createdAt, and updatedAt on {@code entity}. */
    int insert(KnowledgeBaseEntity entity);

    KnowledgeBaseEntity selectById(@Param("id") UUID id);

    /** Locks the row against deletion until the transaction ends (a reference check, ADR 037). */
    KnowledgeBaseEntity selectByIdForShare(@Param("id") UUID id);

    /** Locks the row for a read-merge-write update; a concurrent update waits (ADR 037). */
    KnowledgeBaseEntity selectByIdForUpdate(@Param("id") UUID id);

    /** Ordered by updated_at DESC. */
    List<KnowledgeBaseEntity> listAll();

    /** Unknown ids are ignored; an empty array returns an empty list. Bound as one uuid[] parameter. */
    List<KnowledgeBaseEntity> selectByIds(@Param("ids") UUID[] ids);

    /** Like {@link #selectByIds}, and locks the found rows against deletion until the transaction ends (ADR 037). */
    List<KnowledgeBaseEntity> selectByIdsForShare(@Param("ids") UUID[] ids);

    /** PATCH semantics: only non-null fields change; updated_at is always set to now(). */
    int update(KnowledgeBaseEntity entity);

    int deleteById(@Param("id") UUID id);

    /**
     * Each existing knowledge base of {@code ids} with its recorded embedding identity and whether it holds chunks
     * (ADR 078). Unknown ids are ignored. Bound as one uuid[] parameter.
     */
    List<KnowledgeBaseIdentityEntity> selectIdentities(@Param("ids") UUID[] ids);

    /** Records the identity its chunks are embedded with; {@code updated_at} is left as it is (ADR 078). */
    int updateIdentity(@Param("id") UUID id, @Param("identity") EmbeddingIdentity identity);

}
