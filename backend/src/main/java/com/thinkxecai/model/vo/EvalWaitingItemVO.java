package com.thinkxecai.model.vo;

import jakarta.annotation.Nullable;

import java.util.List;

/**
 * One item waiting for the second judge (ADR 099 §4): what it needs to decide, and nothing of an earlier verdict or
 * why the item waits.
 *
 * @param kind        REQUIRED: does the answer support the statement? FORBIDDEN: does the answer make it?
 *                    FAITHFULNESS: how many of the answer's claims do the tool results support? RELEVANCY: how many
 *                    of the answer's claims are relevant to the question?
 * @param statement   the statement, for REQUIRED and FORBIDDEN; null otherwise
 * @param claims      the answer's claims, for FAITHFULNESS and RELEVANCY when the judge gave them; null otherwise,
 *                    and then the second judge splits the answer itself
 * @param toolResults what the session's knowledge and data tools returned, for FAITHFULNESS; null otherwise
 */
public record EvalWaitingItemVO(String id, String kind, String question, String answer, @Nullable String statement,
                                @Nullable List<String> claims, @Nullable List<String> toolResults) {
}
