package com.thinkxecai.rag.retrieval;

import com.thinkxecai.mapper.ChunkMapper;
import com.thinkxecai.mapper.DocumentMapper;
import com.thinkxecai.model.entity.ChunkMatchEntity;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Keyword candidates: the sections whose title or text share at least one term with the query, by BM25 score on
 * the index of V11, title and text split by the ICU tokenizer (ADR 085). The query is plain text; a blank one
 * returns nothing without a search.
 * <p>
 * A metadata filter selects the ids of the documents that meet it first, as in {@link DenseRetriever}, and the
 * search is kept to their sections inside the index's own query (ADR 075); when no document meets it, nothing
 * is returned. No embedding identity is checked: keyword search reads no vectors, and Hybrid's dense search
 * still refuses a knowledge base embedded with another identity (ADR 078).
 */
@Component
public class KeywordRetriever implements Retriever {

    private final ChunkMapper chunkMapper;
    private final DocumentMapper documentMapper;

    public KeywordRetriever(ChunkMapper chunkMapper, DocumentMapper documentMapper) {
        this.chunkMapper = chunkMapper;
        this.documentMapper = documentMapper;
    }

    @Override
    public List<RetrievedChunk> candidates(String query, List<UUID> kbIds, MetadataFilter filter, int limit) {
        if (query.isBlank()) {
            return List.of();
        }
        UUID[] kbIdArray = kbIds.toArray(UUID[]::new);
        // Null: no filter, every document of the knowledge bases.
        UUID[] docIds = filter.isEmpty() ? null : matchingDocuments(kbIdArray, filter);
        if (docIds != null && docIds.length == 0) {
            return List.of();
        }
        List<ChunkMatchEntity> rows = chunkMapper.searchKeywords(kbIdArray, docIds, query, limit);
        List<RetrievedChunk> ranked = new ArrayList<>(rows.size());
        for (ChunkMatchEntity row : rows) {
            int rank = ranked.size() + 1;
            ranked.add(new RetrievedChunk(row.getId(), row.getDocId(), row.getKbId(), row.getTitle(),
                    row.getContent() == null ? "" : row.getContent(), row.getDocumentName(), row.getKbName(),
                    rank, Provenance.keyword(rank)));
        }
        return ranked;
    }

    private UUID[] matchingDocuments(UUID[] kbIds, MetadataFilter filter) {
        return documentMapper.selectIdsByFilter(kbIds, filter.effectiveAt(), filter.apiVersion(),
                filter.docTypes().toArray(String[]::new), filter.errorCodes().toArray(String[]::new))
                .toArray(UUID[]::new);
    }
}
