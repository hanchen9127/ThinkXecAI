package com.thinkxecai.model;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.metadata.EmptyUsage;
import org.springframework.ai.chat.metadata.Usage;

import static org.assertj.core.api.Assertions.assertThat;

/** What a provider's usage becomes in a reply's metadata (ADR 076). */
class TokenUsageTest {

    @Test
    void aReportedUsageKeepsItsThreeTotals() {
        assertThat(TokenUsage.from(new DefaultUsage(120, 30, 150))).isEqualTo(new TokenUsage(120, 30, 150));
    }

    @Test
    void aMissingTotalIsThePromptPlusTheCompletion() {
        assertThat(TokenUsage.from(new DefaultUsage(120, 30))).isEqualTo(new TokenUsage(120, 30, 150));
    }

    @Test
    void noUsageOrSpringAisEmptyOneIsNone() {
        assertThat(TokenUsage.from(null)).isNull();
        assertThat(TokenUsage.from(new EmptyUsage())).isNull();
    }

    @Test
    void aUsageWithEveryCountZeroOrMissingIsNone() {
        // What Spring AI's Gemini model gives for a response without usageMetadata.
        assertThat(TokenUsage.from(new DefaultUsage(0, 0, 0))).isNull();
        assertThat(TokenUsage.from(usage(null, null, null))).isNull();
        assertThat(TokenUsage.from(usage(0, null, 0))).isNull();
        // One count is enough to keep it.
        assertThat(TokenUsage.from(new DefaultUsage(0, 0, 1))).isEqualTo(new TokenUsage(0, 0, 1));
    }

    @Test
    void aNumberTheProviderLeftOutIsZero() {
        assertThat(TokenUsage.from(usage(12, null, null))).isEqualTo(new TokenUsage(12, 0, 0));
    }

    private static Usage usage(Integer prompt, Integer completion, Integer total) {
        return new Usage() {
            public Integer getPromptTokens() {
                return prompt;
            }

            public Integer getCompletionTokens() {
                return completion;
            }

            public Integer getTotalTokens() {
                return total;
            }

            public Object getNativeUsage() {
                return null;
            }
        };
    }

}
