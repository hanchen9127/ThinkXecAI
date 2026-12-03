package com.thinkxecai.agent;

import com.thinkxecai.agent.tool.RunClock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.ZoneId;

/**
 * Starts each chat run's clock (ADR 073): the real time when the run starts, in the zone of
 * {@code thinkxecai.run-clock.zone}, or the backend machine's zone when that is not set or blank. A zone that is
 * not a valid zone id stops startup, naming the setting.
 */
@Component
public class RunClockFactory {

    static final String ZONE_SETTING = "thinkxecai.run-clock.zone";

    private final Clock clock;
    private final ZoneId zone;

    @Autowired
    public RunClockFactory(@Value("${" + ZONE_SETTING + ":}") String zone) {
        this(zone, Clock.systemUTC());
    }

    /** @param clock where the real time is read; tests pass one they control */
    RunClockFactory(String zone, Clock clock) {
        this.clock = clock;
        this.zone = zoneOf(zone);
    }

    /** The clock of a run starting now: the time is read here, once, and stays for the whole run. */
    public RunClock startRun() {
        return RunClock.fixed(clock.instant(), zone);
    }

    public ZoneId zone() {
        return zone;
    }

    private static ZoneId zoneOf(String value) {
        if (value == null || value.isBlank()) {
            return ZoneId.systemDefault();
        }
        try {
            return ZoneId.of(value.strip());
        } catch (DateTimeException e) {
            throw new IllegalStateException(ZONE_SETTING + ": invalid zone id: " + value, e);
        }
    }

}
