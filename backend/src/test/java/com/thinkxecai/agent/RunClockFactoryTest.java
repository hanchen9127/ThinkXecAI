package com.thinkxecai.agent;

import com.thinkxecai.agent.tool.RunClock;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;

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

    // Scenario: No zone configured uses the machine's
    @Test
    void noZoneOrABlankOneUsesTheMachinesZone() {
        assertThat(new RunClockFactory("", DEC_2_8PM_UTC).startRun().zone()).isEqualTo(ZoneId.systemDefault());
        assertThat(new RunClockFactory("  ", DEC_2_8PM_UTC).zone()).isEqualTo(ZoneId.systemDefault());
        assertThat(new RunClockFactory(null, DEC_2_8PM_UTC).zone()).isEqualTo(ZoneId.systemDefault());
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
        Instant[] now = {Instant.parse("2026-12-03T23:59:00Z")};
        Clock moving = new Clock() {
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
                return now[0];
            }
        };
        RunClock runClock = new RunClockFactory("UTC", moving).startRun();

        now[0] = now[0].plus(Duration.ofMinutes(5));

        assertThat(runClock.time().toInstant()).isEqualTo(Instant.parse("2026-12-03T23:59:00Z"));
        assertThat(runClock.date()).isEqualTo(LocalDate.of(2026, 12, 3));
    }

}
