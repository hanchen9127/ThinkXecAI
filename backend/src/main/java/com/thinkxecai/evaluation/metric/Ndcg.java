package com.thinkxecai.evaluation.metric;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Normalised discounted cumulative gain at k, with binary relevance: a relevant section at rank r gains
 * 1 / log2(r + 1). The ideal ranking puts the relevant sections first, as many as fit in k.
 */
@Component
@Order(4)
public class Ndcg implements RetrievalMetric {

    @Override
    public String name() {
        return "ndcg";
    }

    @Override
    public double score(List<UUID> ranked, Set<UUID> relevant, int k) {
        List<UUID> top = RetrievalMetric.top(ranked, relevant, k);
        double gain = 0;
        for (int i = 0; i < top.size(); i++) {
            if (relevant.contains(top.get(i))) {
                gain += discount(i + 1);
            }
        }
        double ideal = 0;
        for (int rank = 1; rank <= Math.min(relevant.size(), k); rank++) {
            ideal += discount(rank);
        }
        return gain / ideal;
    }

    private static double discount(int rank) {
        return 1 / (Math.log(rank + 1) / Math.log(2));
    }

}
