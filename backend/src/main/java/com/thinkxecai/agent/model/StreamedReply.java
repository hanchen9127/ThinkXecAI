package com.thinkxecai.agent.model;

import com.thinkxecai.model.TokenUsage;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.EmptyUsage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.lang.Nullable;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Joins the pieces of one streamed call into the reply a plain call would have given (ADR 103): the text of every
 * piece in order; the tool calls of every piece in order, whole as the models deliver them (Spring AI merges the
 * pieces of a DeepSeek or Qwen call; Gemini sends each call whole); the usage of the last piece that reports any; and
 * the message metadata, later pieces winning. Gemini's thought signatures are joined as its plain replies keep them
 * ({@link ThinkXecGoogleGenAiChatModel}): those of the pieces with calls when the reply has calls, else all of them.
 */
public final class StreamedReply {

    private StreamedReply() {
    }

    /** @return whether some piece carries a finish reason, as the last piece of a whole stream does */
    public static boolean finished(List<ChatResponse> pieces) {
        return pieces.stream().flatMap(piece -> piece.getResults().stream())
                .anyMatch(generation -> generation.getMetadata() != null
                        && StringUtils.hasText(generation.getMetadata().getFinishReason()));
    }

    /** @return the joined reply, or null when no piece carried a reply */
    @Nullable
    public static ChatResponse join(List<ChatResponse> pieces) {
        StringBuilder text = new StringBuilder();
        List<AssistantMessage.ToolCall> toolCalls = new ArrayList<>();
        Map<String, Object> metadata = new HashMap<>();
        List<Object> callSignatures = new ArrayList<>();
        List<Object> textSignatures = new ArrayList<>();
        Usage usage = null;
        boolean anyReply = false;
        for (ChatResponse piece : pieces) {
            for (Generation generation : piece.getResults()) {
                AssistantMessage output = generation.getOutput();
                if (output == null) {
                    continue;
                }
                anyReply = true;
                if (output.getText() != null) {
                    text.append(output.getText());
                }
                toolCalls.addAll(output.getToolCalls());
                output.getMetadata().forEach((key, value) -> {
                    if (!ThinkXecGoogleGenAiChatModel.THOUGHT_SIGNATURES.equals(key)) {
                        metadata.put(key, value);
                    } else if (value instanceof List<?> signatures) {
                        (output.hasToolCalls() ? callSignatures : textSignatures).addAll(signatures);
                    }
                });
            }
            if (piece.getMetadata() != null && TokenUsage.from(piece.getMetadata().getUsage()) != null) {
                usage = piece.getMetadata().getUsage();
            }
        }
        if (!anyReply) {
            return null;
        }
        List<Object> signatures = toolCalls.isEmpty() ? textSignatures : callSignatures;
        if (!signatures.isEmpty()) {
            metadata.put(ThinkXecGoogleGenAiChatModel.THOUGHT_SIGNATURES, signatures);
        }
        AssistantMessage reply = AssistantMessage.builder()
                .content(text.toString())
                .properties(metadata)
                .toolCalls(toolCalls)
                .build();
        return new ChatResponse(List.of(new Generation(reply)),
                ChatResponseMetadata.builder().usage(usage == null ? new EmptyUsage() : usage).build());
    }

}
