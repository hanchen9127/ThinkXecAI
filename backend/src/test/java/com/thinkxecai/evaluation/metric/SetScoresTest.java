package com.thinkxecai.evaluation.metric;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Values computed by hand. */
class SetScoresTest {

    @Test
    void recallIsOverTheExpectedAndPrecisionOverTheReturned() {
        assertThat(SetScores.of(List.of("R1", "R3", "R4", "R5"), Set.of("R1", "R2"))).isEqualTo(new SetScores(0.5, 0.25));
        assertThat(SetScores.of(List.of("R2", "R1"), Set.of("R1", "R2"))).isEqualTo(new SetScores(1, 1));
        assertThat(SetScores.of(List.of("R3"), Set.of("R1"))).isEqualTo(new SetScores(0, 0));
    }

    @Test
    void nothingReturnedScoresZeroAndNothingExpectedIsNotMeasured() {
        assertThat(SetScores.of(List.of(), Set.of("R1"))).isEqualTo(new SetScores(0, 0));
        assertThatThrownBy(() -> SetScores.of(List.of("R1"), Set.of())).isInstanceOf(IllegalArgumentException.class);
    }

}
