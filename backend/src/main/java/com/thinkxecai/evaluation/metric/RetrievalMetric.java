package com.thinkxecai.evaluation.metric;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * One retrieval metric (ADR 079). Each implementation is a Spring bean, ordered with {@code @Order}, so a report
 * lists the metrics in one fixed order.
 */
public interface RetrievalMetric {

    /** Unique among metrics, for example {@code "recall"}; the key a result and a report use. */
    String name();

    /**
     * The score of one case at {@code k}, from the top {@code k} of {@code ranked} only.
     *
     * @param ranked   the sections returned, best first; may be shorter than {@code k}, or empty
     * @param relevant the sections the case's evidence aligned to; not empty (a case without any is not measured)
     * @param k        at least 1
     */
    double score(List<UUID> ranked, Set<UUID> relevant, int k);

    /** The top {@code k} of {@code ranked}, after checking the arguments every metric shares. */
    static List<UUID> top(List<UUID> ranked, Set<UUID> relevant, int k) {
        if (relevant.isEmpty()) {
            throw new IllegalArgumentException("A case without relevant sections is not measured");
        }
        if (k < 1) {
            throw new IllegalArgumentException("k must be at least 1, got " + k);
        }
        return ranked.subList(0, Math.min(k, ranked.size()));
    }

    /** How many of {@code sections} are relevant. */
    static long hits(List<UUID> sections, Set<UUID> relevant) {
        return sections.stream().filter(relevant::contains).count();
    }

}
