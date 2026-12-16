package com.thinkxecai.rag.retrieval;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * Hybrid: dense and keyword candidates, fused by rank, the best of them re-ranked, the best k returned (ADR 087).
 * A search that finds nothing leaves the other's sections; any stage that fails fails the retrieval.
 */
@Component
public class HybridRetrieval implements RetrievalStrategy {

    public static final String NAME = "hybrid";

    /** The largest k an evaluation run may ask for, which the re-ranked sections must be able to fill. */
    private static final int MIN_COUNT = 20;
    private static final int MAX_COUNT = 100;

    private final Retriever dense;
    private final Retriever keyword;
    private final Fusion fusion;
    private final Reranker reranker;
    private final int candidates;
    private final int rerankCandidates;

    public HybridRetrieval(DenseRetriever dense, KeywordRetriever keyword, Fusion fusion, Reranker reranker,
                           @Value("${thinkxecai.rag.hybrid.candidates}") int candidates,
                           @Value("${thinkxecai.rag.hybrid.rerank-candidates}") int rerankCandidates) {
        this.dense = dense;
        this.keyword = keyword;
        this.fusion = fusion;
        this.reranker = reranker;
        this.candidates = checked("thinkxecai.rag.hybrid.candidates", candidates);
        this.rerankCandidates = checked("thinkxecai.rag.hybrid.rerank-candidates", rerankCandidates);
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Map<String, Integer> settings() {
        return Map.of("candidates", candidates, "rerankCandidates", rerankCandidates);
    }

    @Override
    public List<RetrievedChunk> retrieve(RetrievalRequest request) {
        List<RetrievedChunk> fused = fusion.fuse(List.of(
                dense.candidates(request.query(), request.kbIds(), request.filter(), candidates),
                keyword.candidates(request.query(), request.kbIds(), request.filter(), candidates)));
        return reranker.rerank(request.query(), fused.stream().limit(rerankCandidates).toList(), request.k());
    }

    private static int checked(String setting, int count) {
        if (count < MIN_COUNT || count > MAX_COUNT) {
            throw new IllegalStateException(setting + " must be between " + MIN_COUNT + " and " + MAX_COUNT
                    + ", got " + count);
        }
        return count;
    }

}
