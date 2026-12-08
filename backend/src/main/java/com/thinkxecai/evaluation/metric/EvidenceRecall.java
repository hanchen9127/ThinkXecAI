package com.thinkxecai.evaluation.metric;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/** The share of the relevant sections that are among the top k. */
@Component
@Order(1)
public class EvidenceRecall implements RetrievalMetric {

    @Override
    public String name() {
        return "recall";
    }

    @Override
    public double score(List<UUID> ranked, Set<UUID> relevant, int k) {
        return (double) RetrievalMetric.hits(RetrievalMetric.top(ranked, relevant, k), relevant) / relevant.size();
    }

}
