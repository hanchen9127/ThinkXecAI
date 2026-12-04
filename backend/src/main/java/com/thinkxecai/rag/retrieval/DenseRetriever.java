package com.thinkxecai.rag.retrieval;

import com.thinkxecai.mapper.ChunkMapper;
import com.thinkxecai.mapper.DocumentMapper;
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
 * <p>
 * A metadata filter first selects the ids of the documents that meet it, and the search is then kept to their
 * chunks inside the same strict-order scan (ADR 075). When no document meets it, nothing is returned and the
 * query is not embedded.
 */
@Component
public class DenseRetriever implements Retriever {

    private final EmbeddingModel embeddingModel;
    private final ChunkMapper chunkMapper;
    private final DocumentMapper documentMapper;
    private final TransactionTemplate readOnlyTransaction;

    public DenseRetriever(EmbeddingModel embeddingModel, ChunkMapper chunkMapper, DocumentMapper documentMapper,
                          PlatformTransactionManager transactionManager) {
        this.embeddingModel = embeddingModel;
        this.chunkMapper = chunkMapper;
        this.documentMapper = documentMapper;
        this.readOnlyTransaction = new TransactionTemplate(transactionManager);
        this.readOnlyTransaction.setReadOnly(true);
    }

    @Override
    public List<RetrievedChunk> candidates(String query, List<UUID> kbIds, MetadataFilter filter, int limit) {
        UUID[] kbIdArray = kbIds.toArray(UUID[]::new);
        // Null: no filter, every document of the knowledge bases (MetadataFilter.NONE keeps v1's search as it was).
        UUID[] docIds = filter.isEmpty() ? null : matchingDocuments(kbIdArray, filter);
        if (docIds != null && docIds.length == 0) {
            return List.of();
        }
        float[] queryEmbedding = embeddingModel.embed(query);
        List<ChunkMatchEntity> rows = readOnlyTransaction.execute(status -> {
            chunkMapper.enableStrictOrderScan();
            return docIds == null
                    ? chunkMapper.searchSimilar(kbIdArray, queryEmbedding, limit)
                    : chunkMapper.searchSimilar(kbIdArray, docIds, queryEmbedding, limit);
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

    private UUID[] matchingDocuments(UUID[] kbIds, MetadataFilter filter) {
        return documentMapper.selectIdsByFilter(kbIds, filter.effectiveAt(), filter.apiVersion(),
                filter.docTypes().toArray(String[]::new), filter.errorCodes().toArray(String[]::new))
                .toArray(UUID[]::new);
    }

}
