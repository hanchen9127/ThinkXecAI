package com.thinkxecai.evaluation.scoring;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CountTest {

    @Test
    void aShareIsOfAWholeAndNullOverNothing() {
        assertThat(new Count(3, 4).share()).isEqualTo(0.75);
        assertThat(new Count(0, 0).share()).isNull();
    }

    @Test
    void aPartIsNeverMoreThanTheWholeNorBelowNothing() {
        assertThatThrownBy(() -> new Count(5, 4)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("5 of 4");
        assertThatThrownBy(() -> new Count(-1, 4)).isInstanceOf(IllegalArgumentException.class);
    }

}
