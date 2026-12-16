package com.thinkxecai.rag.retrieval;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Hybrid: dense and keyword candidates, fused by rank, the best of them re-ranked, and the fused and the re-ranked
 * order fused again, so neither decides alone; the best k are returned (ADR 087, ADR 090). Re-ranking can be turned
 * off, and the fused order is then the result.
 * A search that finds nothing leaves the other's sections; any stage that fails fails the retrieval.
 */
@Component
public class HybridRetrieval implements RetrievalStrategy {

    public static final String NAME = "hybrid";

    /** The largest k an evaluation run may ask for, which the re-ranked sections must be able to fill. */
    private static final int MIN_COUNT = 20;
    private static final int MAX_COUNT = 100;
    private static final int NO_RERANKING = 0;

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
        if (outOfRange(candidates)) {
            throw new IllegalStateException("thinkxecai.rag.hybrid.candidates must be between " + MIN_COUNT + " and "
                    + MAX_COUNT + ", got " + candidates);
        }
        if (rerankCandidates != NO_RERANKING && outOfRange(rerankCandidates)) {
            throw new IllegalStateException("thinkxecai.rag.hybrid.rerank-candidates must be " + NO_RERANKING
                    + " (no re-ranking) or between " + MIN_COUNT + " and " + MAX_COUNT + ", got " + rerankCandidates);
        }
        this.candidates = candidates;
        this.rerankCandidates = rerankCandidates;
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
        if (rerankCandidates == NO_RERANKING) {
            return fused.stream().limit(request.k()).toList();
        }
        List<RetrievedChunk> best = fused.stream().limit(rerankCandidates).toList();
        return combined(best, reranker.rerank(request.query(), best, best.size())).stream().limit(request.k()).toList();
    }

    /**
     * The same sections by both their fused and their re-ranked rank; a tie keeps the fused order. Each keeps the
     * scores of the two stages: the sum that orders them here is not recorded.
     */
    private List<RetrievedChunk> combined(List<RetrievedChunk> fused, List<RetrievedChunk> reranked) {
        Map<UUID, Provenance> provenance = reranked.stream()
                .collect(Collectors.toMap(RetrievedChunk::chunkId, RetrievedChunk::provenance));
        return fusion.fuse(List.of(fused, reranked)).stream()
                .map(section -> section.rankedAgain(section.rank(), provenance.get(section.chunkId())))
                .toList();
    }

    private static boolean outOfRange(int count) {
        return count < MIN_COUNT || count > MAX_COUNT;
    }

}
