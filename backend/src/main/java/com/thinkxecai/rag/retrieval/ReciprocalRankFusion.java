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
        byScore.sort(Comparator.comparingDouble((RetrievedChunk section) -> scores.get(section.chunkId())).reversed());
        List<RetrievedChunk> fused = new ArrayList<>(byScore.size());
        for (RetrievedChunk section : byScore) {
            fused.add(section.rankedAgain(fused.size() + 1,
                    section.provenance().fused(scores.get(section.chunkId()))));
        }
        return fused;
    }

}
