package com.thinkxecai.rag.retrieval;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Reciprocal rank fusion: a section scores the sum of {@code 1 / (60 + rank)} over the lists that hold it (ADR 087).
 * Only ranks count, so dense distances and BM25 scores never need a common scale.
 */
@Component
public class ReciprocalRankFusion implements Fusion {

    private static final int RANK_CONSTANT = 60;

    @Override
    public List<RetrievedChunk> fuse(List<List<RetrievedChunk>> rankedLists) {
        // In the order the sections are first met, which the stable sort below keeps for equal scores.
        Map<UUID, RetrievedChunk> sections = new LinkedHashMap<>();
        Map<UUID, Double> scores = new LinkedHashMap<>();
        for (List<RetrievedChunk> list : rankedLists) {
            for (RetrievedChunk section : list) {
                sections.merge(section.chunkId(), section, (first, again) ->
                        first.rankedAgain(first.rank(), first.provenance().mergedWith(again.provenance())));
                scores.merge(section.chunkId(), 1.0 / (RANK_CONSTANT + section.rank()), Double::sum);
            }
        }
        List<RetrievedChunk> byScore = new ArrayList<>(sections.values());
        byScore.sort(Comparator.comparingLong((RetrievedChunk section) -> comparable(scores.get(section.chunkId())))
                .reversed());
        List<RetrievedChunk> fused = new ArrayList<>(byScore.size());
        for (RetrievedChunk section : byScore) {
            fused.add(section.rankedAgain(fused.size() + 1,
                    section.provenance().fused(scores.get(section.chunkId()))));
        }
        return fused;
    }

    /**
     * Equal sums of different ranks can differ in a double's last digit (12 and 28 against 39 and 6), which would
     * order a tie by chance. Twelve decimals drop that, and unequal sums are much farther apart.
     */
    private static long comparable(double score) {
        return Math.round(score * 1e12);
    }

}
