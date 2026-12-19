package com.thinkxecai.agent;

import com.thinkxecai.conditions.ConditionExtractor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

/**
 * A chat model that answers from a script and records every prompt it gets, so runtime tests need no
 * real model. A script step either returns a reply or throws; running out of steps is a test error.
 * Safe to call from executor threads (runs started through the scheduler). The case-condition extraction call of an
 * Agentic run (ADR 096) is answered from its own script, {@code {}} when it has none, and recorded apart, so a run's
 * script and {@link #prompts} hold the run's own calls only.
 */
class ScriptedChatModel implements ChatModel {

    private final Deque<Supplier<ChatResponse>> script = new ConcurrentLinkedDeque<>();
    final List<Prompt> prompts = new CopyOnWriteArrayList<>();
    private final Deque<Supplier<ChatResponse>> extractionScript = new ConcurrentLinkedDeque<>();
    final List<Prompt> extractions = new CopyOnWriteArrayList<>();

    /** The next extraction call replies {@code json}. */
    ScriptedChatModel thenExtract(String json) {
        extractionScript.add(() -> reply(json));
        return this;
    }

    /** The next extraction call fails. */
    ScriptedChatModel thenExtractionFails() {
        extractionScript.add(() -> {
            throw new IllegalStateException("Extraction failed (scripted)");
        });
        return this;
    }

    ScriptedChatModel then(Supplier<ChatResponse> step) {
        script.add(step);
        return this;
    }

    ScriptedChatModel thenReply(String text) {
        return then(() -> reply(text));
    }

    ScriptedChatModel thenCall(String text, AssistantMessage.ToolCall... calls) {
        return then(() -> calls(text, calls));
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        if (isExtraction(prompt)) {
            extractions.add(prompt);
            Supplier<ChatResponse> step = extractionScript.poll();
            return step == null ? reply("{}") : step.get();
        }
        prompts.add(prompt);
        Supplier<ChatResponse> step = script.poll();
        if (step == null) {
            throw new IllegalStateException("The script has no reply for call " + prompts.size());
        }
        return step.get();
    }

    private static boolean isExtraction(Prompt prompt) {
        return !prompt.getInstructions().isEmpty() && prompt.getInstructions().get(0) instanceof SystemMessage system
                && ConditionExtractor.INSTRUCTIONS.equals(system.getText());
    }

    static ChatResponse reply(String text) {
        return new ChatResponse(List.of(new Generation(AssistantMessage.builder().content(text).build())));
    }

    static ChatResponse calls(String text, AssistantMessage.ToolCall... calls) {
        return new ChatResponse(List.of(new Generation(
                AssistantMessage.builder().content(text).toolCalls(Arrays.asList(calls)).build())));
    }

    /** The same response, reporting the tokens its call used, as a provider does (ADR 076). */
    static ChatResponse withUsage(ChatResponse response, int promptTokens, int completionTokens) {
        return new ChatResponse(response.getResults(), ChatResponseMetadata.builder()
                .usage(new DefaultUsage(promptTokens, completionTokens)).build());
    }

    static AssistantMessage.ToolCall call(String id, String name, String arguments) {
        return new AssistantMessage.ToolCall(id, "function", name, arguments);
    }

}
