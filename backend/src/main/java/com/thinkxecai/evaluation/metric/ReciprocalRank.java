package com.thinkxecai.evaluation.metric;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/** 1 divided by the rank of the first relevant section among the top k, or 0 with none; its mean is MRR. */
@Component
@Order(3)
public class ReciprocalRank implements RetrievalMetric {

    @Override
    public String name() {
        return "mrr";
    }

    @Override
    public double score(List<UUID> ranked, Set<UUID> relevant, int k) {
        List<UUID> top = RetrievalMetric.top(ranked, relevant, k);
        for (int i = 0; i < top.size(); i++) {
            if (relevant.contains(top.get(i))) {
                return 1.0 / (i + 1);
            }
        }
        return 0;
    }

}
