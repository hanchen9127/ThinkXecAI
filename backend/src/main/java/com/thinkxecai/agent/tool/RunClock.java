package com.thinkxecai.agent.tool;

import org.springframework.ai.chat.model.ToolContext;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Objects;

/**
 * The one time of a run (ADR 073): read once when the run starts, or set to a case's time in an evaluation run,
 * and never moving after that. The runtime instructions and every tool that answers the time or date use it, so
 * "today" means the same in the model's text and in the tools. Tools read it from their {@link ToolContext} with {@link #from}.
 */
public final class RunClock {

    /** The tool context key the runtime puts the run's clock under. */
    public static final String CONTEXT_KEY = "runClock";

    private final Clock clock;

    private RunClock(Clock clock) {
        this.clock = clock;
    }

    /** A run clock that stays at {@code instant}, seen in {@code zone}. */
    public static RunClock fixed(Instant instant, ZoneId zone) {
        return new RunClock(Clock.fixed(Objects.requireNonNull(instant), Objects.requireNonNull(zone)));
    }

    /**
     * The clock of the run that called the tool. There is no fallback to the live time: a tool called without
     * the run's clock fails, and the model is told (ADR 041), instead of answering from the machine's clock.
     *
     * @throws IllegalStateException if the context holds no run clock
     */
    public static RunClock from(ToolContext toolContext) {
        Object value = toolContext == null ? null : toolContext.getContext().get(CONTEXT_KEY);
        if (value instanceof RunClock runClock) {
            return runClock;
        }
        throw new IllegalStateException("The tool was called without the run's clock");
    }

    /** The run's time, in the run clock's zone. */
    public ZonedDateTime time() {
        return ZonedDateTime.now(clock);
    }

    /** The run's date, in the run clock's zone. */
    public LocalDate date() {
        return LocalDate.now(clock);
    }

    public ZoneId zone() {
        return clock.getZone();
    }

    /** A {@link Clock} fixed at the run's time, for code that takes one. */
    public Clock clock() {
        return clock;
    }

    @Override
    public String toString() {
        return "RunClock[" + time() + "]";
    }

}
