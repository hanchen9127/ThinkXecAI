package com.thinkxecai.agent.model;

import com.thinkxecai.model.TokenUsage;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** One streamed call's pieces joined into the reply a plain call gives (ADR 103). */
class StreamedReplyTest {

    private static final String SIGNATURES = ThinkXecGoogleGenAiChatModel.THOUGHT_SIGNATURES;

    private static ChatResponse piece(String text, Map<String, Object> metadata, AssistantMessage.ToolCall... calls) {
        return new ChatResponse(List.of(new Generation(AssistantMessage.builder().content(text).properties(metadata)
                .toolCalls(List.of(calls)).build())));
    }

    private static ChatResponse piece(String text, AssistantMessage.ToolCall... calls) {
        return piece(text, Map.of(), calls);
    }

    private static ChatResponse usage(int prompt, int completion) {
        return new ChatResponse(List.of(), ChatResponseMetadata.builder()
                .usage(new DefaultUsage(prompt, completion)).build());
    }

    private static AssistantMessage.ToolCall call(String id) {
        return new AssistantMessage.ToolCall(id, "function", "getDate", "{}");
    }

    private static AssistantMessage output(ChatResponse reply) {
        return reply.getResult().getOutput();
    }

    // Scenario: A streamed reply with tool calls
    @Test
    void textAndToolCallsJoinInOrderWithTheUsageOfTheLastPieceThatReportsAny() {
        ChatResponse reply = StreamedReply.join(List.of(piece("Let me "), piece("check."), piece("", call("a")),
                piece("", call("b")), usage(11, 6), new ChatResponse(List.of())));

        assertThat(output(reply).getText()).isEqualTo("Let me check.");
        assertThat(output(reply).getToolCalls()).extracting(AssistantMessage.ToolCall::id).containsExactly("a", "b");
        assertThat(TokenUsage.from(reply.getMetadata().getUsage())).isEqualTo(new TokenUsage(11, 6, 17));
        assertThat(reply.getResults()).hasSize(1);
    }

    @Test
    void laterUsageReplacesEarlierAndAReplyWithoutAnyHasNone() {
        assertThat(TokenUsage.from(StreamedReply.join(List.of(usage(5, 1), piece("A"), usage(11, 6)))
                .getMetadata().getUsage())).isEqualTo(new TokenUsage(11, 6, 17));
        assertThat(TokenUsage.from(StreamedReply.join(List.of(piece("A"))).getMetadata().getUsage())).isNull();
    }

    @Test
    void noPieceWithAReplyGivesNone() {
        assertThat(StreamedReply.join(List.of())).isNull();
        assertThat(StreamedReply.join(List.of(usage(11, 6)))).isNull();
    }

    @Test
    void laterMetadataWinsAndGeminisSignaturesAreThoseOfItsCalls() {
        ChatResponse reply = StreamedReply.join(List.of(
                piece("Checking.", Map.of("finishReason", "NONE", SIGNATURES, List.of("text-sig"))),
                piece("", Map.of(SIGNATURES, List.of("sig-a")), call("a")),
                piece("", Map.of("finishReason", "STOP", SIGNATURES, List.of("sig-b")), call("b"))));

        assertThat(output(reply).getMetadata()).containsEntry("finishReason", "STOP")
                .containsEntry(SIGNATURES, List.of("sig-a", "sig-b"));
    }

    @Test
    void aTextOnlyReplyKeepsTheSignaturesOfItsText() {
        ChatResponse reply = StreamedReply.join(List.of(piece("One ", Map.of(SIGNATURES, List.of("s1"))),
                piece("phone.", Map.of(SIGNATURES, List.of("s2")))));

        assertThat(output(reply).getMetadata()).containsEntry(SIGNATURES, List.of("s1", "s2"));
    }

}
