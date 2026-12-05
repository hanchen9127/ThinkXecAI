package com.thinkxecai.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.ai.chat.metadata.EmptyUsage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.lang.Nullable;

/**
 * The tokens one model call used, as its provider reported them (ADR 076), stored with the reply the call
 * produced. Totals only, the same for every provider; a provider's own breakdown (cache hits, reasoning tokens)
 * is not kept.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record TokenUsage(int promptTokens, int completionTokens, int totalTokens) {

    /** Null when the provider reported nothing: Spring AI then gives an {@link EmptyUsage}, or no usage at all. */
    @Nullable
    public static TokenUsage from(@Nullable Usage usage) {
        if (usage == null || usage instanceof EmptyUsage) {
            return null;
        }
        return new TokenUsage(orZero(usage.getPromptTokens()), orZero(usage.getCompletionTokens()),
                orZero(usage.getTotalTokens()));
    }

    private static int orZero(@Nullable Integer tokens) {
        return tokens == null ? 0 : tokens;
    }

}
