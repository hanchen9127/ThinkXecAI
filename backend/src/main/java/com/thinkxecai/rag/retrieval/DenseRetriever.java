package com.thinkxecai.rag.retrieval;

import com.thinkxecai.exception.EmbeddingIdentityMismatchException;
import com.thinkxecai.mapper.ChunkMapper;
import com.thinkxecai.mapper.DocumentMapper;
import com.thinkxecai.mapper.KnowledgeBaseMapper;
import com.thinkxecai.model.entity.ChunkMatchEntity;
import com.thinkxecai.model.entity.KnowledgeBaseIdentityEntity;
import com.thinkxecai.rag.embedding.EmbeddingIdentity;
import com.thinkxecai.rag.embedding.EmbeddingIdentitySource;
import com.thinkxecai.service.EmbeddingService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Dense candidates: the query's bge-m3 embedding against each chunk's, by L2 distance on unit vectors
 * (version 1's distance). Every chunk of the requested knowledge bases is compared, so none is missed (ADR 088).
 * The query is embedded first, and no transaction is opened here, so no database connection is held while Ollama
 * works.
 * <p>
 * A metadata filter first selects the ids of the documents that meet it, and the search is then kept to their
 * chunks (ADR 075). When no document meets it, nothing is returned and the query is not embedded.
 * <p>
 * Before either, each searched knowledge base that holds chunks must have been embedded with the current embedding
 * identity; one that was not fails the whole search, with every differing value in the log (ADR 078).
 */
@Slf4j
@Component
public class DenseRetriever implements Retriever {

    private final EmbeddingService embeddingService;
    private final EmbeddingIdentitySource identitySource;
    private final KnowledgeBaseMapper knowledgeBaseMapper;
    private final ChunkMapper chunkMapper;
    private final DocumentMapper documentMapper;

    public DenseRetriever(EmbeddingService embeddingService, EmbeddingIdentitySource identitySource,
                          KnowledgeBaseMapper knowledgeBaseMapper, ChunkMapper chunkMapper,
                          DocumentMapper documentMapper) {
        this.embeddingService = embeddingService;
        this.identitySource = identitySource;
        this.knowledgeBaseMapper = knowledgeBaseMapper;
        this.chunkMapper = chunkMapper;
        this.documentMapper = documentMapper;
    }

    @Override
    public List<RetrievedChunk> candidates(String query, List<UUID> kbIds, MetadataFilter filter, int limit) {
        UUID[] kbIdArray = kbIds.toArray(UUID[]::new);
        // Before the filter's shortcut, so a filter that matches nothing does not hide a mismatch.
        checkIdentities(kbIdArray);
        // Null: no filter, every document of the knowledge bases (MetadataFilter.NONE keeps v1's search as it was).
        UUID[] docIds = Candidates.documentsMeeting(documentMapper, kbIdArray, filter);
        if (docIds != null && docIds.length == 0) {
            return List.of();
        }
        float[] queryEmbedding = embeddingService.embed(query);
        List<ChunkMatchEntity> rows = docIds == null
                ? chunkMapper.searchSimilar(kbIdArray, queryEmbedding, limit)
                : chunkMapper.searchSimilar(kbIdArray, docIds, queryEmbedding, limit);
        return Candidates.ranked(rows, Provenance::dense);
    }

    /** Fails when any knowledge base holding chunks was embedded with another, or no recorded, identity. */
    private void checkIdentities(UUID[] kbIds) {
        EmbeddingIdentity current = identitySource.current();
        List<String> mismatched = new ArrayList<>();
        for (KnowledgeBaseIdentityEntity knowledgeBase : knowledgeBaseMapper.selectIdentities(kbIds)) {
            List<String> mismatches = knowledgeBase.mismatches(current);
            if (!mismatches.isEmpty()) {
                log.warn("Search refused: knowledge base {} holds chunks of another embedding identity: {}",
                        knowledgeBase.label(), String.join("; ", mismatches));
                mismatched.add(knowledgeBase.label());
            }
        }
        if (!mismatched.isEmpty()) {
            throw new EmbeddingIdentityMismatchException("Knowledge bases embedded with another embedding identity "
                    + "than the current " + current + ": " + String.join(", ", mismatched));
        }
    }

}
