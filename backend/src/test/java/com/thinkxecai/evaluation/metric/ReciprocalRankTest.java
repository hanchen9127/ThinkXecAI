package com.thinkxecai.evaluation.metric;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static com.thinkxecai.evaluation.metric.Sections.A;
import static com.thinkxecai.evaluation.metric.Sections.A_AND_B;
import static com.thinkxecai.evaluation.metric.Sections.X;
import static com.thinkxecai.evaluation.metric.Sections.X_A_Y_B_Z;
import static com.thinkxecai.evaluation.metric.Sections.Y;
import static com.thinkxecai.evaluation.metric.Sections.Z;
import static org.assertj.core.api.Assertions.assertThat;

/** Scenario "MRR and nDCG by hand", reciprocal-rank half (evaluation spec). */
class ReciprocalRankTest {

    private final RetrievalMetric reciprocalRank = new ReciprocalRank();

    @Test
    void isNamedMrr() {
        assertThat(reciprocalRank.name()).isEqualTo("mrr");
    }

    @Test
    void theSpecsExampleByHand() {
        assertThat(reciprocalRank.score(X_A_Y_B_Z, A_AND_B, 1)).isEqualTo(0.0);
        assertThat(reciprocalRank.score(X_A_Y_B_Z, A_AND_B, 3)).isEqualTo(0.5);
        assertThat(reciprocalRank.score(X_A_Y_B_Z, A_AND_B, 5)).isEqualTo(0.5);
    }

    @Test
    void aRelevantSectionFirstIsOne() {
        assertThat(reciprocalRank.score(List.of(A), A_AND_B, 3)).isEqualTo(1.0);
    }

    @Test
    void aRelevantSectionBeyondKCountsNothing() {
        assertThat(reciprocalRank.score(List.of(X, Y, Z, A), Set.of(A), 3)).isEqualTo(0.0);
        assertThat(reciprocalRank.score(List.of(X, Y, Z, A), Set.of(A), 4)).isEqualTo(0.25);
    }

    @Test
    void nothingReturnedIsZero() {
        assertThat(reciprocalRank.score(List.of(), A_AND_B, 3)).isEqualTo(0.0);
    }

}
