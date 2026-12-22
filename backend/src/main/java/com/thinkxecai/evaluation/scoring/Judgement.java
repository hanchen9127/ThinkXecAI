package com.thinkxecai.evaluation.scoring;

import jakarta.annotation.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * What the judge said of one answer (ADR 099 §3). What it gave no usable verdict on, after one retry, waits for the
 * second judge.
 *
 * @param required           by position: whether the answer supports each required statement
 * @param forbidden          by position: whether the answer makes each forbidden statement
 * @param claims             the answer's claims; null when the judge gave none usable, so relevancy and faithfulness
 *                           both wait
 * @param faithfulnessWaits  whether the judge gave no usable verdict on whether the claims are supported
 * @param calls              the model calls made, retries included
 * @param tokens             over those calls; null when no call reported usage
 */
public record Judgement(List<Verdict> required, List<Verdict> forbidden, @Nullable List<Claim> claims,
                        boolean faithfulnessWaits, int calls, @Nullable Integer tokens) {

    public Judgement {
        required = List.copyOf(required);
        forbidden = List.copyOf(forbidden);
        claims = claims == null ? null : List.copyOf(claims);
    }

    /**
     * A verdict on one statement.
     *
     * @param holds true when a required statement is supported or a forbidden one made; null while it waits
     * @param reason the judge's reason; null while it waits
     */
    public record Verdict(@Nullable Boolean holds, @Nullable String reason) {

        static final Verdict WAITS = new Verdict(null, null);

        public boolean waits() {
            return holds == null;
        }

    }

    /**
     * One claim of the answer.
     *
     * @param supported whether the session's tool results support it; false for every claim when there are none,
     *                  null while the faithfulness waits
     */
    public record Claim(String text, boolean relevant, @Nullable Boolean supported) {
    }

    /** The share of the claims relevant to the question; null while it waits or when there are no claims. */
    @Nullable
    public Count relevancy() {
        if (claims == null || claims.isEmpty()) {
            return null;
        }
        return new Count((int) claims.stream().filter(Claim::relevant).count(), claims.size());
    }

    /** The share of the claims the tool results support; null while it waits or when there are no claims. */
    @Nullable
    public Count faithfulness() {
        if (claims == null || claims.isEmpty() || faithfulnessWaits) {
            return null;
        }
        return new Count((int) claims.stream().filter(claim -> Boolean.TRUE.equals(claim.supported())).count(),
                claims.size());
    }

    /**
     * Whether a case passes: every required statement is supported and no forbidden one made. One that is not
     * supported, or one made, fails it at once; otherwise a verdict still waiting leaves it undecided, as null.
     *
     * @param required  by position, null while one waits
     * @param forbidden by position, null while one waits
     */
    @Nullable
    public static Boolean passes(List<Boolean> required, List<Boolean> forbidden) {
        if (required.stream().anyMatch(Boolean.FALSE::equals) || forbidden.stream().anyMatch(Boolean.TRUE::equals)) {
            return false;
        }
        boolean waits = required.stream().anyMatch(Objects::isNull) || forbidden.stream().anyMatch(Objects::isNull);
        return waits ? null : true;
    }

    /** The verdicts as {@link #passes} reads them. */
    static List<Boolean> holds(List<Verdict> verdicts) {
        return verdicts.stream().map(Verdict::holds).toList();
    }

}
