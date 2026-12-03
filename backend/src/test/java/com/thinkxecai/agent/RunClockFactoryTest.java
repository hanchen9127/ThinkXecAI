package com.thinkxecai.agent;

import com.thinkxecai.agent.tool.DateTool;
import com.thinkxecai.agent.tool.RunClock;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Map;
import java.util.TimeZone;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RunClockFactoryTest {

    private static final Clock DEC_2_8PM_UTC = Clock.fixed(Instant.parse("2026-12-02T20:00:00Z"), ZoneOffset.UTC);

    // Scenario: The configured zone sets the date
    @Test
    void theConfiguredZoneSetsTheRunsTimeAndDate() {
        RunClock runClock = new RunClockFactory("Australia/Sydney", DEC_2_8PM_UTC).startRun();

        assertThat(runClock.time()).isEqualTo(
                ZonedDateTime.of(2026, 12, 3, 7, 0, 0, 0, ZoneId.of("Australia/Sydney")));
        assertThat(runClock.date()).isEqualTo(LocalDate.of(2026, 12, 3));
        // A zone behind UTC as well, so the test fails on a machine in Sydney too if the setting were ignored.
        RunClock losAngeles = new RunClockFactory("America/Los_Angeles", DEC_2_8PM_UTC).startRun();
        assertThat(losAngeles.time()).isEqualTo(
                ZonedDateTime.of(2026, 12, 2, 12, 0, 0, 0, ZoneId.of("America/Los_Angeles")));
        assertThat(losAngeles.date()).isEqualTo(LocalDate.of(2026, 12, 2));
    }

    // Scenario: No zone configured uses the machine's. The machine's zone is set to one that is neither UTC
    // nor this machine's own, so a factory that fell back to anything else fails here and on CI alike.
    @Test
    void noZoneOrABlankOneUsesTheMachinesZone() {
        TimeZone before = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kolkata"));
            ZoneId kolkata = ZoneId.of("Asia/Kolkata");

            assertThat(new RunClockFactory("", DEC_2_8PM_UTC).startRun().zone()).isEqualTo(kolkata);
            assertThat(new RunClockFactory("  ", DEC_2_8PM_UTC).zone()).isEqualTo(kolkata);
            assertThat(new RunClockFactory(null, DEC_2_8PM_UTC).zone()).isEqualTo(kolkata);
        } finally {
            TimeZone.setDefault(before);
        }
    }

    // Scenario: An invalid zone stops startup
    @Test
    void anInvalidZoneFailsNamingTheSetting() {
        assertThatThrownBy(() -> new RunClockFactory("Mars/Olympus", DEC_2_8PM_UTC))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("thinkxecai.run-clock.zone: invalid zone id: Mars/Olympus");
    }

    // Scenario: An invalid zone stops startup (the context does not start)
    @Test
    void theBackendDoesNotStartWithAnInvalidZone() {
        new ApplicationContextRunner()
                .withUserConfiguration(RunClockFactory.class)
                .withPropertyValues("thinkxecai.run-clock.zone=Mars/Olympus")
                .run(context -> assertThat(context).hasFailed().getFailure()
                        .hasStackTraceContaining("thinkxecai.run-clock.zone: invalid zone id: Mars/Olympus"));
        new ApplicationContextRunner()
                .withUserConfiguration(RunClockFactory.class)
                .withPropertyValues("thinkxecai.run-clock.zone=Europe/Paris")
                .run(context -> assertThat(context.getBean(RunClockFactory.class).zone())
                        .isEqualTo(ZoneId.of("Europe/Paris")));
    }

    @Test
    void aRunsTimeIsReadOnceWhenItStarts() {
        MovableClock realTime = new MovableClock(Instant.parse("2031-07-14T10:00:00Z"));
        RunClock runClock = new RunClockFactory("UTC", realTime).startRun();

        realTime.now = realTime.now.plus(Duration.ofMinutes(5));

        assertThat(runClock.time().toInstant()).isEqualTo(Instant.parse("2031-07-14T10:00:00Z"));
    }

    // Scenario: A run that crosses midnight keeps its date
    @Test
    void aRunThatCrossesMidnightKeepsItsDate() {
        // 23:59 on 2031-07-14 in Sydney (UTC+10 in July); far from the present, so the real date cannot match
        MovableClock realTime = new MovableClock(Instant.parse("2031-07-14T13:59:00Z"));
        RunClockFactory runClocks = new RunClockFactory("Australia/Sydney", realTime);
        RunClock runClock = runClocks.startRun();
        ToolContext toolContext = new ToolContext(Map.of(RunClock.CONTEXT_KEY, runClock));

        realTime.now = Instant.parse("2031-07-14T14:30:00Z");

        assertThat(runClocks.startRun().date()).as("a run starting now").isEqualTo(LocalDate.of(2031, 7, 15));
        assertThat(new DateTool().getDate(toolContext)).isEqualTo("2031-07-14");
    }

    /** The real time, as a test sets it. */
    private static final class MovableClock extends Clock {

        private Instant now;

        private MovableClock(Instant now) {
            this.now = now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }

    }

}
