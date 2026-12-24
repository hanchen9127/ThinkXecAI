package com.thinkxecai.model.dto;

import com.thinkxecai.model.ChatRunOutcome;
import org.springframework.lang.Nullable;

import java.util.UUID;

/**
 * What a save of a chat run's messages records about the run, in the same transaction (ADR 102).
 *
 * @param messageId the user message the run answers
 * @param steps     the steps saved so far, or null to keep the stored count (a notice saved by the runner)
 * @param ending    how the run ended when this save ends it, else null
 */
public record RunCheckpoint(UUID messageId, @Nullable Integer steps, @Nullable ChatRunOutcome ending) {

    /** A step's save that does not end the run. */
    public static RunCheckpoint step(UUID messageId, int steps) {
        return new RunCheckpoint(messageId, steps, null);
    }

    /** The save of the runner's notice, which ends the run with {@code ending}. */
    public static RunCheckpoint notice(UUID messageId, ChatRunOutcome ending) {
        return new RunCheckpoint(messageId, null, ending);
    }
}
