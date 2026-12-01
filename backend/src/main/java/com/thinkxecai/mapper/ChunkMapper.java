package com.thinkxecai.mapper;

import com.thinkxecai.model.entity.ChunkEntity;
import com.thinkxecai.model.entity.ChunkMatchEntity;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

/**
 * SQL lives in resources/mapper/ChunkMapper.xml. Embeddings travel as {@code float[]} and are
 * converted to the pgvector text literal by PgVectorTypeHandler, so the XML casts them with
 * {@code ::vector}.
 */
public interface ChunkMapper {

    /** Fills in the database-generated id and createdAt. {@code embedding} must have 1024 dimensions. */
    int insert(ChunkEntity entity);

    /** Includes the embedding. */
    ChunkEntity selectById(@Param("id") UUID id);

    /**
     * Makes filtered HNSW searches in the current transaction keep scanning until {@code limit} rows
     * pass the {@code kb_id} filter. Without it the index returns about {@code hnsw.ef_search} (40)
     * nearest rows across all knowledge bases and filters afterwards, so a small knowledge base can
     * get fewer results than exist. Has no effect outside a transaction.
     */
    void enableStrictOrderScan();

    /**
     * The {@code limit} chunks of the given knowledge bases closest to {@code queryEmbedding} by L2
     * distance, as one list, nearest first, with their document and knowledge-base names. An empty array
     * matches nothing. Bound as one uuid[] parameter.
     */
    List<ChunkMatchEntity> searchSimilar(@Param("kbIds") UUID[] kbIds,
                                         @Param("queryEmbedding") float[] queryEmbedding,
                                         @Param("limit") int limit);

}
