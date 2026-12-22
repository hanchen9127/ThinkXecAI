package com.thinkxecai.evaluation.scoring;

import jakarta.annotation.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * One scored case as it reads now (ADR 099): its stored counts, and its verdicts as settled so far. Whether it passes,
 * and its steps, are read from these, so a verdict the second judge settles later changes them.
 *
 * @param answered     whether the run ended with an answer; one without is not judged
 * @param required     by position: whether the answer supports each required statement; null while one waits
 * @param forbidden    by position: whether the answer makes each forbidden statement; null while one waits
 * @param faithfulness supported of all claims; null without an answer or claims, or while it waits
 * @param relevancy    relevant of all claims; null without an answer or claims, or while it waits
 * @param waits        whether any of its verdicts or scores still waits for the second judge
 */
public record ScoredCase(String externalId, String questionType, boolean answered, List<Boolean> required,
                         List<Boolean> forbidden, @Nullable Count faithfulness, @Nullable Count relevancy,
                         Count tools, Trajectory.Steps steps, Count calls, @Nullable Boolean onlySupportCases,
                         boolean waits) {

    public ScoredCase {
        // Stream.toList keeps the nulls of what waits; List.copyOf would refuse them.
        required = required.stream().toList();
        forbidden = forbidden.stream().toList();
    }

    /** Whether it passes; null without an answer, and while a verdict waits and none has failed it. */
    @Nullable
    public Boolean passes() {
        return answered ? Judgement.passes(required, forbidden) : null;
    }

    /** Whether it has an answer whose pass still waits. */
    public boolean undecided() {
        return answered && passes() == null;
    }

    /**
     * Whether the answer supports every required statement, as the conclusion step reads it: false without an answer,
     * null while one waits and none is unsupported.
     */
    @Nullable
    public Boolean concluded() {
        if (!answered || required.stream().anyMatch(Boolean.FALSE::equals)) {
            return false;
        }
        return required.stream().anyMatch(Objects::isNull) ? null : true;
    }

    /** The steps completed; null while the conclusion waits. */
    @Nullable
    public Count stepsCount() {
        return steps.count(concluded());
    }

}
