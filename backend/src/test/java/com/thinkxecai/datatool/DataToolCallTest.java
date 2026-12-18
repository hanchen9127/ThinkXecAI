package com.thinkxecai.datatool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;

/** A data tool call's two times: the one it reads at, never after the run clock's. */
class DataToolCallTest {

    private static final OffsetDateTime EARLIER = OffsetDateTime.parse("2026-03-02T00:00:00Z");
    private static final OffsetDateTime LATER = OffsetDateTime.parse("2026-03-06T00:00:00Z");

    @Test
    void aTimeAtOrBeforeTheRunClockIsKept() {
        assertThat(new DataToolCall(EARLIER, LATER).time()).isEqualTo(EARLIER);
        assertThat(new DataToolCall(LATER, LATER).now()).isEqualTo(LATER);
    }

    @Test
    void aTimeAfterTheRunClockIsRefused() {
        assertThatThrownBy(() -> new DataToolCall(LATER, EARLIER))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("after the run clock");
    }

    @Test
    void bothTimesAreRequired() {
        assertThatThrownBy(() -> new DataToolCall(null, LATER)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new DataToolCall(EARLIER, null)).isInstanceOf(NullPointerException.class);
    }

}
