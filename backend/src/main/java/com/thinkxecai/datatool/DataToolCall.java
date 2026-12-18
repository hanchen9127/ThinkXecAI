package com.thinkxecai.datatool;

import java.time.OffsetDateTime;
import java.util.Objects;

/**
 * What one call of a data tool knows besides its arguments.
 *
 * @param time the time the call sees: its {@code asOf}, or the run clock's time without one, never later than the
 *             run clock (ADR 094); UTC
 * @param now  the run clock's time, which retention also counts back from (ADR 094 §4); UTC
 */
public record DataToolCall(OffsetDateTime time, OffsetDateTime now) {

    public DataToolCall {
        Objects.requireNonNull(time, "time");
        Objects.requireNonNull(now, "now");
        if (time.isAfter(now)) {
            throw new IllegalArgumentException("time " + time + " is after the run clock's " + now);
        }
    }

}
