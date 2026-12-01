package com.thinkxecai.rag.retrieval;

import com.thinkxecai.mapper.ChunkMapper;
import com.thinkxecai.model.entity.ChunkMatchEntity;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Dense candidates: the query's bge-m3 embedding against each chunk's, by L2 distance on unit vectors
 * (version 1's search, moved here). The query is embedded before any transaction, so no database connection
 * is held while Ollama works; the search then runs in its own read-only transaction, where
 * {@code SET LOCAL hnsw.iterative_scan = strict_order} keeps a filtered index scan going until it has
 * {@code limit} rows of the requested knowledge bases (ADR 024).
 */
@Component
public class DenseRetriever implements Retriever {

    private final EmbeddingModel embeddingModel;
    private final ChunkMapper chunkMapper;
    private final TransactionTemplate readOnlyTransaction;

    public DenseRetriever(EmbeddingModel embeddingModel, ChunkMapper chunkMapper,
                          PlatformTransactionManager transactionManager) {
        this.embeddingModel = embeddingModel;
        this.chunkMapper = chunkMapper;
        this.readOnlyTransaction = new TransactionTemplate(transactionManager);
        this.readOnlyTransaction.setReadOnly(true);
    }

    @Override
    public List<RetrievedChunk> candidates(String query, List<UUID> kbIds, MetadataFilter filter, int limit) {
        if (!filter.isEmpty()) {
            throw new IllegalArgumentException("Metadata filters are not supported yet");
        }
        float[] queryEmbedding = embeddingModel.embed(query);
        List<ChunkMatchEntity> rows = readOnlyTransaction.execute(status -> {
            chunkMapper.enableStrictOrderScan();
            return chunkMapper.searchSimilar(kbIds.toArray(UUID[]::new), queryEmbedding, limit);
        });
        List<RetrievedChunk> ranked = new ArrayList<>(rows.size());
        for (ChunkMatchEntity row : rows) {
            int rank = ranked.size() + 1;
            ranked.add(new RetrievedChunk(row.getId(), row.getDocId(), row.getKbId(), row.getTitle(),
                    row.getContent() == null ? "" : row.getContent(), row.getDocumentName(), row.getKbName(),
                    rank, Provenance.dense(rank)));
        }
        return ranked;
    }

}
