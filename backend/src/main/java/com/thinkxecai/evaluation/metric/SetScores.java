package com.thinkxecai.evaluation.metric;

import java.util.Collection;
import java.util.Set;

/**
 * Recall and precision over everything a run returned, without a k (ADR 097): an Agentic case's sections as a whole,
 * and its records. Not a {@link RetrievalMetric}, so retrieval reports do not change. Stored as JSON under these names.
 *
 * @param recall    the expected items among those returned, over all expected
 * @param precision the expected items among those returned, over all returned; 0 when none was returned
 */
public record SetScores(double recall, double precision) {

    /**
     * @param returned each once
     * @param expected not empty (a case that expects nothing is not measured)
     */
    public static <T> SetScores of(Collection<T> returned, Set<T> expected) {
        if (expected.isEmpty()) {
            throw new IllegalArgumentException("A case that expects nothing is not measured");
        }
        long hits = returned.stream().filter(expected::contains).count();
        return new SetScores((double) hits / expected.size(), returned.isEmpty() ? 0 : (double) hits / returned.size());
    }

}
