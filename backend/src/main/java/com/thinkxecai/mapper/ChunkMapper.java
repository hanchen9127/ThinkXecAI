package com.thinkxecai.mapper;

import com.thinkxecai.model.entity.ChunkEntity;
import com.thinkxecai.model.entity.ChunkNameEntity;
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
     * Every chunk of the knowledge base with what its embedding is made from (id, title, heading path, content),
     * without the embedding, ordered by id: what a re-embed reads (ADR 081).
     */
    List<ChunkEntity> listForEmbedding(@Param("kbId") UUID kbId);

    /** The ids of every chunk of the knowledge base, in no particular order. */
    List<UUID> listIds(@Param("kbId") UUID kbId);

    /** Replaces one chunk's embedding, nothing else. Returns 0 when the chunk is no longer stored. */
    int updateEmbedding(@Param("id") UUID id, @Param("embedding") float[] embedding);

    /**
     * Makes filtered HNSW searches in the current transaction keep scanning until {@code limit} rows
     * pass the {@code kb_id} (and {@code doc_id}) filter. Without it the index returns about {@code hnsw.ef_search} (40)
     * nearest rows across all knowledge bases and filters afterwards, so a small knowledge base can
     * get fewer results than exist. Has no effect outside a transaction.
     */
    void enableStrictOrderScan();

    /**
     * The {@code limit} chunks of the given knowledge bases closest to {@code queryEmbedding} by L2
     * distance, as one list, nearest first, with their document and knowledge-base names. An empty array
     * matches nothing. Bound as one uuid[] parameter.
     */
    default List<ChunkMatchEntity> searchSimilar(UUID[] kbIds, float[] queryEmbedding, int limit) {
        return searchSimilar(kbIds, null, queryEmbedding, limit);
    }

    /**
     * As {@link #searchSimilar(UUID[], float[], int)}, kept to the chunks of {@code docIds} when it is not null
     * (the documents a metadata filter selected, ADR 075). The condition is part of the scan ordered by distance,
     * so with {@link #enableStrictOrderScan()} the index keeps going until {@code limit} rows pass it.
     */
    List<ChunkMatchEntity> searchSimilar(@Param("kbIds") UUID[] kbIds, @Param("docIds") UUID[] docIds,
                                         @Param("queryEmbedding") float[] queryEmbedding,
                                         @Param("limit") int limit);

    /**
     * The at most {@code limit} chunks of the given knowledge bases whose title or content shares at least one term
     * with {@code query}, by BM25 score, highest first, then by id, with their document and knowledge-base names
     * (ADR 085). Kept to the chunks of {@code docIds} when it is not null (the documents a metadata filter
     * selected). Both conditions are part of the index's own query, so better matches elsewhere never take the
     * places. The query is plain text, split by the index's tokenizer; one without terms matches nothing.
     */
    List<ChunkMatchEntity> searchKeywords(@Param("kbIds") UUID[] kbIds, @Param("docIds") UUID[] docIds,
                                          @Param("query") String query, @Param("limit") int limit);

    /**
     * The ids of the chunks titled {@code title} of the document in {@code kbId} whose front matter has
     * {@code doc_id = docId}: how benchmark evidence finds its chunk (ADR 077). Empty when there is none.
     */
    List<UUID> selectIdsByDocIdAndTitle(@Param("kbId") UUID kbId, @Param("docId") String docId,
                                        @Param("title") String title);

    /**
     * The title, document name, and knowledge-base name of each of the given chunks that is still stored, in no
     * particular order; an id not returned is a chunk no longer stored. Bound as one uuid[] parameter.
     */
    List<ChunkNameEntity> listNames(@Param("ids") UUID[] ids);

}
