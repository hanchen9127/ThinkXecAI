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
    void aNumberTheProviderLeftOutIsZero() {
        Usage partial = new Usage() {
            public Integer getPromptTokens() {
                return 12;
            }

            public Integer getCompletionTokens() {
                return null;
            }

            public Integer getTotalTokens() {
                return null;
            }

            public Object getNativeUsage() {
                return null;
            }
        };
        assertThat(TokenUsage.from(partial)).isEqualTo(new TokenUsage(12, 0, 0));
    }

}
