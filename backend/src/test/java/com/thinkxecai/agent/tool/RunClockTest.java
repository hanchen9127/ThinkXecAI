package com.thinkxecai.agent.tool;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RunClockTest {

    private static final ZoneId SYDNEY = ZoneId.of("Australia/Sydney");

    @Test
    void aFixedClockGivesItsTimeDateAndZone() {
        RunClock runClock = RunClock.fixed(Instant.parse("2026-12-02T20:00:00Z"), SYDNEY);

        assertThat(runClock.time()).isEqualTo(ZonedDateTime.of(2026, 12, 3, 7, 0, 0, 0, SYDNEY));
        assertThat(runClock.date()).isEqualTo(LocalDate.of(2026, 12, 3));
        assertThat(runClock.zone()).isEqualTo(SYDNEY);
        assertThat(runClock.clock().instant()).isEqualTo(Instant.parse("2026-12-02T20:00:00Z"));
    }

    @Test
    void aToolReadsTheRunClockFromItsContext() {
        RunClock runClock = RunClock.fixed(Instant.parse("2026-03-15T09:30:00Z"), ZoneId.of("UTC"));

        assertThat(RunClock.from(new ToolContext(Map.of(RunClock.CONTEXT_KEY, runClock)))).isSameAs(runClock);
    }

    @Test
    void aToolCalledWithoutTheRunClockFailsInsteadOfReadingTheLiveTime() {
        assertThatThrownBy(() -> RunClock.from(new ToolContext(Map.of())))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("run's clock");
        assertThatThrownBy(() -> RunClock.from(new ToolContext(Map.of(RunClock.CONTEXT_KEY, "2026-03-15"))))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> RunClock.from(null)).isInstanceOf(IllegalStateException.class);
    }

}
