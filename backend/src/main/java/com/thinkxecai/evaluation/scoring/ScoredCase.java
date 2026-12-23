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
 * @param faithfulness supported of all claims; null until judged, or without claims
 * @param relevancy    relevant of all claims; null until judged, or without claims
 * @param tools        required tools used; null, with {@code steps} and {@code calls}, for a Naive or Hybrid case,
 *                     whose trajectory is not measured
 * @param waits        whether it waits for its judge, or a statement of it for the second judge
 * @param difficulty   the case's difficulty, 1 to 5
 * @param overlap      of its settled required statements that word overlap checked, those it got right; null when
 *                     there is none
 */
public record ScoredCase(String externalId, String questionType, boolean answered, List<Boolean> required,
                         List<Boolean> forbidden, @Nullable Count faithfulness, @Nullable Count relevancy,
                         @Nullable Count tools, @Nullable Trajectory.Steps steps, @Nullable Count calls,
                         @Nullable Boolean onlySupportCases,
                         boolean waits, int difficulty, @Nullable Count overlap) {

    public ScoredCase {
        // Stream.toList keeps the nulls of what waits; List.copyOf would refuse them.
        required = required.stream().toList();
        forbidden = forbidden.stream().toList();
    }

    /**
     * Whether it passes: every required statement is supported and no forbidden one made. One that is not supported,
     * or one made, fails it at once; otherwise it is undecided, as null, while it waits: until its answer is judged,
     * and while a statement waits for the second judge. Null without an answer.
     */
    @Nullable
    public Boolean passes() {
        if (!answered) {
            return null;
        }
        if (required.stream().anyMatch(Boolean.FALSE::equals) || forbidden.stream().anyMatch(Boolean.TRUE::equals)) {
            return false;
        }
        return waits ? null : true;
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

    /** The steps completed; null while the conclusion waits, and for a case without a trajectory. */
    @Nullable
    public Count stepsCount() {
        return steps == null ? null : steps.count(concluded());
    }

}
