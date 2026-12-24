package com.thinkxecai.agent.model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.chat.client.ChatClient;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/**
 * Every model name an agent can be saved with resolves, and nothing else does (ADR 040); without a
 * Gemini key, Gemini is refused like an unknown name, so a run on it leaves a notice (ADR 050).
 */
class ChatClientRegistryTest {

    private static final String GEMINI_KEY = "gemini-key";

    private final ChatClient deepSeek = mock(ChatClient.class);
    private final ChatClient gemini = mock(ChatClient.class);
    private final ChatClient qwen = mock(ChatClient.class);
    private final Map<String, ChatClient> clients =
            Map.of("deepseek-flash", deepSeek, "gemini-3.8-flash", gemini, "qwen3.8-flash", qwen);
    private final ChatClient geminiStream = mock(ChatClient.class);
    private final StreamingChatClients streams = new StreamingChatClients(Map.of("gemini-3.8-flash", geminiStream));
    private final ChatClientRegistry registry = new ChatClientRegistry(clients, streams, GEMINI_KEY);

    @Test
    void eachModelNameResolvesToItsClient() {
        assertThat(registry.get("deepseek-flash")).isSameAs(deepSeek);
        assertThat(registry.get("gemini-3.8-flash")).isSameAs(gemini);
        assertThat(registry.get("qwen3.8-flash")).isSameAs(qwen);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " "})
    void withoutAGeminiKeyGeminiIsRefusedAndTheOthersResolve(String geminiKey) {
        ChatClientRegistry withoutGemini = new ChatClientRegistry(clients, streams, geminiKey);

        assertThatThrownBy(() -> withoutGemini.get("gemini-3.8-flash"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Chat model gemini-3.8-flash is not configured: its API key is not set");
        assertThat(withoutGemini.get("deepseek-flash")).isSameAs(deepSeek);
        assertThat(withoutGemini.get("qwen3.8-flash")).isSameAs(qwen);
    }

    @Test
    void anUnknownNameFailsNamingTheRegisteredOnes() {
        assertThatThrownBy(() -> registry.get("gpt-5.4-mini"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Unknown chat model: gpt-5.4-mini (registered: deepseek-flash, gemini-3.8-flash, qwen3.8-flash)");
    }

    @Test
    void namesAreMatchedExactly() {
        assertThatThrownBy(() -> registry.get("DeepSeek-Chat")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> registry.get(" deepseek-flash")).isInstanceOf(IllegalArgumentException.class);
    }

    // ADR 103: Gemini streams through a client of its own; the others through their plain client
    @Test
    void aModelStreamsThroughItsOwnStreamingClientWhereItHasOne() {
        assertThat(registry.getForStreaming("gemini-3.8-flash")).isSameAs(geminiStream);
        assertThat(registry.getForStreaming("deepseek-flash")).isSameAs(deepSeek);
        assertThat(registry.getForStreaming("qwen3.8-flash")).isSameAs(qwen);
    }

    // ADR 103: DeepSeek's and Qwen's streams end with a finish reason; Gemini's client gives every piece one
    @Test
    void onlyAModelWhoseStreamsEndWithAFinishReasonIsCheckedForIt() {
        assertThat(registry.streamEndsWithFinish("deepseek-flash")).isTrue();
        assertThat(registry.streamEndsWithFinish("qwen3.8-flash")).isTrue();
        assertThat(registry.streamEndsWithFinish("gemini-3.8-flash")).isFalse();
    }

    @Test
    void streamingIsRefusedAsAPlainCallIs() {
        assertThatThrownBy(() -> registry.getForStreaming("gpt-5.4-mini")).isInstanceOf(IllegalArgumentException.class);
        ChatClientRegistry withoutGemini = new ChatClientRegistry(clients, streams, "");
        assertThatThrownBy(() -> withoutGemini.getForStreaming("gemini-3.8-flash"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("not configured");
    }

    @Test
    void noNameFails() {
        assertThatThrownBy(() -> registry.get(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("Unknown chat model: null");
    }

    @Test
    void aMissingClientFailsAtStartup() {
        assertThatThrownBy(() -> new ChatClientRegistry(Map.of("deepseek-flash", deepSeek, "gemini-3.8-flash", gemini),
                streams, GEMINI_KEY))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("missing: [qwen3.8-flash]");
    }

    @Test
    void anUnexpectedClientFailsAtStartup() {
        Map<String, ChatClient> withExtra = Map.of("deepseek-flash", deepSeek, "gemini-3.8-flash", gemini,
                "qwen3.8-flash", qwen, "gpt-5.4-mini", mock(ChatClient.class));

        assertThatThrownBy(() -> new ChatClientRegistry(withExtra, streams, GEMINI_KEY))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("unexpected: [gpt-5.4-mini]");
    }

}
