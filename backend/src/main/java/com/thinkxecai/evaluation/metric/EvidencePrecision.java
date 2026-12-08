package com.thinkxecai.evaluation.metric;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * The share of the top k sections that are relevant, divided by the sections returned within the top k, not by k
 * (ADR 079): a search that returns fewer sections is not penalised for the missing ones. 0 when none is returned.
 */
@Component
@Order(2)
public class EvidencePrecision implements RetrievalMetric {

    @Override
    public String name() {
        return "precision";
    }

    @Override
    public double score(List<UUID> ranked, Set<UUID> relevant, int k) {
        List<UUID> top = RetrievalMetric.top(ranked, relevant, k);
        return top.isEmpty() ? 0 : (double) RetrievalMetric.hits(top, relevant) / top.size();
    }

}
