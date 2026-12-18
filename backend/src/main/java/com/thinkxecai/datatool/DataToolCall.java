package com.thinkxecai.datatool;

import java.time.OffsetDateTime;
import java.util.Objects;

/**
 * What one call of a data tool knows besides its arguments.
 *
 * @param time the time the call sees: its {@code asOf}, or the run clock's time without one, never later than the
 *             run clock (ADR 094); UTC
 */
public record DataToolCall(OffsetDateTime time) {

    public DataToolCall {
        Objects.requireNonNull(time, "time");
    }

}
