package com.thinkxecai.rag.retrieval;

/**
 * How a section was found: the rank or score each pipeline stage gave it, null when that stage did not run
 * or did not find it. Naive sets only {@code denseRank}, keyword search only {@code keywordRank}; fusion and
 * re-ranking come later.
 */
public record Provenance(Integer denseRank, Integer keywordRank, Double fusedScore, Double rerankScore) {

    public static Provenance dense(int rank) {
        return new Provenance(rank, null, null, null);
    }

    public static Provenance keyword(int rank) {
        return new Provenance(null, rank, null, null);
    }

}
