package com.thinkxecai.evaluation.metric;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static com.thinkxecai.evaluation.metric.Sections.A;
import static com.thinkxecai.evaluation.metric.Sections.A_AND_B;
import static com.thinkxecai.evaluation.metric.Sections.X;
import static com.thinkxecai.evaluation.metric.Sections.X_A_Y_B_Z;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Scenarios "Recall and precision by hand" and "Fewer sections than k", recall half (evaluation spec). */
class EvidenceRecallTest {

    private final RetrievalMetric recall = new EvidenceRecall();

    @Test
    void isNamedRecall() {
        assertThat(recall.name()).isEqualTo("recall");
    }

    @Test
    void theSpecsExampleByHand() {
        assertThat(recall.score(X_A_Y_B_Z, A_AND_B, 1)).isEqualTo(0.0);
        assertThat(recall.score(X_A_Y_B_Z, A_AND_B, 3)).isEqualTo(0.5);
        assertThat(recall.score(X_A_Y_B_Z, A_AND_B, 5)).isEqualTo(1.0);
    }

    @Test
    void fewerSectionsThanK() {
        assertThat(recall.score(List.of(A), A_AND_B, 3)).isEqualTo(0.5);
    }

    /** Scenario "Another section of the evidence document is a miss": a section that is not relevant counts 0. */
    @Test
    void onlyARelevantSectionCounts() {
        assertThat(recall.score(List.of(X), Set.of(A), 3)).isEqualTo(0.0);
    }

    @Test
    void nothingReturnedIsZero() {
        assertThat(recall.score(List.of(), A_AND_B, 3)).isEqualTo(0.0);
    }

    @Test
    void aCaseWithoutRelevantSectionsIsNotScored() {
        assertThatThrownBy(() -> recall.score(X_A_Y_B_Z, Set.of(), 3)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void kBelowOneIsRefused() {
        assertThatThrownBy(() -> recall.score(X_A_Y_B_Z, A_AND_B, 0)).isInstanceOf(IllegalArgumentException.class);
    }

}
