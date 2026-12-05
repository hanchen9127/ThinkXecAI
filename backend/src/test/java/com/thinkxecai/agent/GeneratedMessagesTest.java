package com.thinkxecai.agent;

import com.thinkxecai.model.ChatMessageMetadata;
import com.thinkxecai.model.ChatMessageRole;
import com.thinkxecai.model.TokenUsage;
import com.thinkxecai.model.ToolCallMetadata;
import com.thinkxecai.model.dto.ChatMessageDTO;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The stored form of a model call's reply: its tool calls and its usage, each only when there is one (ADR 076). */
class GeneratedMessagesTest {

    private static final TokenUsage USAGE = new TokenUsage(120, 30, 150);
    private static final AssistantMessage.ToolCall CALL =
            new AssistantMessage.ToolCall("call_1", "function", "getDate", "{}");
    private static final ToolCallMetadata STORED_CALL = new ToolCallMetadata("call_1", "function", "getDate", "{}");

    @Test
    void aTextReplyWithoutUsageHasNoMetadata() {
        ChatMessageDTO message = GeneratedMessages.assistant(new AssistantMessage("Hi."), null);

        assertThat(message.getRole()).isEqualTo(ChatMessageRole.ASSISTANT);
        assertThat(message.getContent()).isEqualTo("Hi.");
        assertThat(message.getMetadata()).isNull();
    }

    @Test
    void aTextReplyWithUsageHoldsTheUsageAlone() {
        ChatMessageDTO message = GeneratedMessages.assistant(new AssistantMessage("Hi."), USAGE);

        assertThat(message.getMetadata()).isEqualTo(new ChatMessageMetadata(null, null, USAGE));
    }

    @Test
    void callsWithoutUsageHoldTheCallsAlone() {
        ChatMessageDTO message = GeneratedMessages.assistant(withCalls(CALL), null);

        assertThat(message.getContent()).isEmpty();
        assertThat(message.getMetadata()).isEqualTo(new ChatMessageMetadata(List.of(STORED_CALL), null, null));
    }

    @Test
    void callsWithUsageHoldBoth() {
        ChatMessageDTO message = GeneratedMessages.assistant(withCalls(CALL), USAGE);

        assertThat(message.getMetadata()).isEqualTo(new ChatMessageMetadata(List.of(STORED_CALL), null, USAGE));
    }

    @Test
    void aCallWithoutAnIdIsRefused() {
        AssistantMessage reply = withCalls(new AssistantMessage.ToolCall(" ", "function", "getDate", "{}"));

        assertThatThrownBy(() -> GeneratedMessages.assistant(reply, USAGE))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("getDate");
    }

    private static AssistantMessage withCalls(AssistantMessage.ToolCall... calls) {
        return AssistantMessage.builder().content("").toolCalls(List.of(calls)).build();
    }

}
