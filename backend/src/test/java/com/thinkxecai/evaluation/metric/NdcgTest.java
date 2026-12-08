package com.thinkxecai.evaluation.metric;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static com.thinkxecai.evaluation.metric.Sections.A;
import static com.thinkxecai.evaluation.metric.Sections.A_AND_B;
import static com.thinkxecai.evaluation.metric.Sections.B;
import static com.thinkxecai.evaluation.metric.Sections.C;
import static com.thinkxecai.evaluation.metric.Sections.D;
import static com.thinkxecai.evaluation.metric.Sections.X;
import static com.thinkxecai.evaluation.metric.Sections.X_A_Y_B_Z;
import static com.thinkxecai.evaluation.metric.Sections.Y;
import static com.thinkxecai.evaluation.metric.Sections.Z;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** Scenario "MRR and nDCG by hand", nDCG half (evaluation spec). */
class NdcgTest {

    private final RetrievalMetric ndcg = new Ndcg();

    @Test
    void isNamedNdcg() {
        assertThat(ndcg.name()).isEqualTo("ndcg");
    }

    /**
     * By hand: gains 1/log2(3) = 0.6309 at rank 2 and 1/log2(5) = 0.4307 at rank 4; the ideal puts A and B at ranks
     * 1 and 2, 1 + 0.6309. At k 3: 0.6309 / 1.6309 = 0.3869; at k 5: 1.0616 / 1.6309 = 0.6509.
     */
    @Test
    void theSpecsExampleByHand() {
        assertThat(ndcg.score(X_A_Y_B_Z, A_AND_B, 1)).isEqualTo(0.0);
        assertThat(ndcg.score(X_A_Y_B_Z, A_AND_B, 3)).isCloseTo(0.3869, within(0.00005));
        assertThat(ndcg.score(X_A_Y_B_Z, A_AND_B, 5)).isCloseTo(0.6509, within(0.00005));
    }

    @Test
    void theIdealRankingScoresOne() {
        assertThat(ndcg.score(List.of(A, B, X), A_AND_B, 5)).isCloseTo(1.0, within(1e-12));
    }

    /** Four relevant sections, k 3: the ideal has only 3 places, so the first three relevant score 1. */
    @Test
    void theIdealIsCappedAtK() {
        assertThat(ndcg.score(List.of(A, B, C), Set.of(A, B, C, D), 3)).isCloseTo(1.0, within(1e-12));
    }

    @Test
    void aRelevantSectionBeyondKCountsNothing() {
        assertThat(ndcg.score(List.of(X, Y, Z, A), Set.of(A), 3)).isEqualTo(0.0);
    }

    @Test
    void nothingReturnedIsZero() {
        assertThat(ndcg.score(List.of(), A_AND_B, 3)).isEqualTo(0.0);
    }

}
