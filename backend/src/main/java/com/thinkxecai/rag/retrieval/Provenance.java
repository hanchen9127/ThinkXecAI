package com.thinkxecai.rag.retrieval;

/**
 * How a section was found: the rank or score each pipeline stage gave it, null when that stage did not run
 * or did not find it. Naive sets only {@code denseRank}, keyword search only {@code keywordRank}; fusion
 * joins the two and adds {@code fusedScore}, and re-ranking adds {@code rerankScore}.
 */
public record Provenance(Integer denseRank, Integer keywordRank, Double fusedScore, Double rerankScore) {

    public static Provenance dense(int rank) {
        return new Provenance(rank, null, null, null);
    }

    public static Provenance keyword(int rank) {
        return new Provenance(null, rank, null, null);
    }

    /** The ranks of both, for a section two lists hold; this one's where both have a value. */
    Provenance mergedWith(Provenance other) {
        return new Provenance(denseRank != null ? denseRank : other.denseRank,
                keywordRank != null ? keywordRank : other.keywordRank, fusedScore, rerankScore);
    }

    /** The same provenance with the fusion's score added. */
    Provenance fused(double score) {
        return new Provenance(denseRank, keywordRank, score, rerankScore);
    }

    /** The same provenance with the re-ranker's score added. */
    Provenance reranked(double score) {
        return new Provenance(denseRank, keywordRank, fusedScore, score);
    }

}
