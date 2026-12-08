package com.thinkxecai.evaluation.metric;

import org.junit.jupiter.api.Test;

import java.util.List;

import static com.thinkxecai.evaluation.metric.Sections.A;
import static com.thinkxecai.evaluation.metric.Sections.A_AND_B;
import static com.thinkxecai.evaluation.metric.Sections.X;
import static com.thinkxecai.evaluation.metric.Sections.X_A_Y_B_Z;
import static org.assertj.core.api.Assertions.assertThat;

/** Scenarios "Recall and precision by hand" and "Fewer sections than k", precision half (evaluation spec). */
class EvidencePrecisionTest {

    private final RetrievalMetric precision = new EvidencePrecision();

    @Test
    void isNamedPrecision() {
        assertThat(precision.name()).isEqualTo("precision");
    }

    @Test
    void theSpecsExampleByHand() {
        assertThat(precision.score(X_A_Y_B_Z, A_AND_B, 1)).isEqualTo(0.0);
        assertThat(precision.score(X_A_Y_B_Z, A_AND_B, 3)).isEqualTo(1.0 / 3);
        assertThat(precision.score(X_A_Y_B_Z, A_AND_B, 5)).isEqualTo(0.4);
    }

    /** Divided by the sections returned, not by k (ADR 079). */
    @Test
    void fewerSectionsThanK() {
        assertThat(precision.score(List.of(A), A_AND_B, 3)).isEqualTo(1.0);
        assertThat(precision.score(List.of(A, X), A_AND_B, 10)).isEqualTo(0.5);
    }

    @Test
    void nothingReturnedIsZero() {
        assertThat(precision.score(List.of(), A_AND_B, 3)).isEqualTo(0.0);
    }

}
