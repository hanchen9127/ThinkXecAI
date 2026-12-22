package com.thinkxecai.model.vo;

import jakarta.annotation.Nullable;

import java.util.List;

/**
 * One item waiting for a judge outside the application (ADR 099 §3, §4): what it needs to decide, and nothing of an
 * earlier verdict or why the item waits.
 *
 * @param id          the item's id, to post its verdict to
 * @param kind        ANSWER: a judgement of the whole answer. REQUIRED: a second verdict on whether the answer supports
 *                    {@code statement}
 * @param required    the case's required statements, by position, for ANSWER; null otherwise
 * @param forbidden   the case's forbidden statements, by position, for ANSWER; null otherwise
 * @param toolResults what the session's knowledge and data tools returned, oldest first, for ANSWER; null otherwise
 * @param statement   the statement, for REQUIRED; null otherwise
 */
public record EvalWaitingItemVO(String id, String kind, String question, String answer,
                                @Nullable List<String> required, @Nullable List<String> forbidden,
                                @Nullable List<String> toolResults, @Nullable String statement) {
}
