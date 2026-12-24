package com.thinkxecai.agent;

import com.thinkxecai.conditions.ConditionExtractor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;

import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

/**
 * A chat model that answers from a script and records every prompt it gets, so runtime tests need no
 * real model. A script step either returns a reply or throws; running out of steps is a test error.
 * Safe to call from executor threads (runs started through the scheduler). The case-condition extraction call of an
 * Agentic run (ADR 096) is answered from its own script, {@code {}} when it has none, and recorded apart, so a run's
 * script and {@link #prompts} hold the run's own calls only.
 * <p>
 * A chat run streams (ADR 103): a step then comes as one piece, unless it was scripted as pieces
 * ({@link #thenPieces}, {@link #thenPiecesThenFails}), which a plain call cannot take.
 */
class ScriptedChatModel implements ChatModel {

    private final Deque<Supplier<ChatResponse>> script = new ConcurrentLinkedDeque<>();
    /** The pieces of the script's steps that stream, by step. */
    private final Map<Supplier<ChatResponse>, Supplier<Flux<ChatResponse>>> pieces = new ConcurrentHashMap<>();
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

    /** The next call streams these pieces, the last with a reply carrying the finish reason; only a streamed call. */
    ScriptedChatModel thenPieces(ChatResponse... parts) {
        ChatResponse[] finished = parts.clone();
        for (int i = finished.length - 1; i >= 0; i--) {
            if (!finished[i].getResults().isEmpty()) {
                finished[i] = finished(finished[i]);
                break;
            }
        }
        return streamed(() -> Flux.just(finished));
    }

    /** The next call streams these pieces and ends as if whole, with no finish reason: a body cut short. */
    ScriptedChatModel thenPiecesCutShort(ChatResponse... parts) {
        return streamed(() -> Flux.just(parts));
    }

    /** The next call streams these pieces, then fails with {@code failure}. */
    ScriptedChatModel thenPiecesThenFails(RuntimeException failure, ChatResponse... parts) {
        return streamed(() -> Flux.concat(Flux.just(parts), Flux.error(failure)));
    }

    private ScriptedChatModel streamed(Supplier<Flux<ChatResponse>> flux) {
        // A lambda of its own per step (it captures the pieces), so each step is a key of its own.
        Supplier<ChatResponse> step = () -> {
            throw new IllegalStateException("A step scripted as pieces needs a streamed call, not " + flux);
        };
        pieces.put(step, flux);
        return then(step);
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

    /** A streamed call: the next step's pieces, or the step as one piece. */
    @Override
    public Flux<ChatResponse> stream(Prompt prompt) {
        if (isExtraction(prompt)) {
            return Flux.defer(() -> Flux.just(call(prompt)));
        }
        return Flux.defer(() -> {
            prompts.add(prompt);
            Supplier<ChatResponse> step = script.poll();
            if (step == null) {
                return Flux.error(new IllegalStateException("The script has no reply for call " + prompts.size()));
            }
            Supplier<Flux<ChatResponse>> parts = pieces.remove(step);
            return parts != null ? parts.get() : Flux.defer(() -> Flux.just(finished(step.get())));
        });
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

    /** The same response, its replies ending a stream as the models end one: with a finish reason (ADR 103). */
    static ChatResponse finished(ChatResponse response) {
        return new ChatResponse(response.getResults().stream()
                .map(generation -> new Generation(generation.getOutput(),
                        ChatGenerationMetadata.builder().finishReason("STOP").build()))
                .toList(), response.getMetadata());
    }

    static AssistantMessage.ToolCall call(String id, String name, String arguments) {
        return new AssistantMessage.ToolCall(id, "function", name, arguments);
    }

}
