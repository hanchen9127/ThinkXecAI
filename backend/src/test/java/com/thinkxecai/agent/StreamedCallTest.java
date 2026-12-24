package com.thinkxecai.agent;

import com.thinkxecai.agent.model.ModelStream;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.retry.autoconfigure.SpringAiRetryProperties;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.ArrayDeque;
import java.util.Deque;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

/** A chat run's streamed call: the text so far goes out at most every 100 ms and once at the end (ADR 103). */
class StreamedCallTest {

    private static final UUID SESSION = UUID.randomUUID();
    /** The times, in nanoseconds, the call reads: one per piece, then one at the end; the last repeats. */
    private final Deque<Long> times = new ArrayDeque<>();

    private long now() {
        return times.size() > 1 ? times.poll() : times.isEmpty() ? 0 : times.peek();
    }
    private final List<String> published = new ArrayList<>();
    private final GeneratedMessagePublisher publisher = new GeneratedMessagePublisher() {
        @Override
        public void publish(UUID sessionId, com.thinkxecai.model.vo.ChatMessageVO message) {
        }

        @Override
        public void publishText(UUID sessionId, String textSoFar) {
            published.add(textSoFar);
        }
    };

    /** A piece that arrives {@code atMillis} after the call started. */
    private ChatResponse piece(long atMillis, String text, AssistantMessage.ToolCall... calls) {
        return new ChatResponse(List.of(new org.springframework.ai.chat.model.Generation(
                AssistantMessage.builder().content(text).toolCalls(List.of(calls)).build())));
    }

    private ChatResponse call(GeneratedMessagePublisher to, Flux<ChatResponse> pieces) {
        ChatClient client = ChatClient.builder(new org.springframework.ai.chat.model.ChatModel() {
            @Override
            public ChatResponse call(Prompt prompt) {
                throw new UnsupportedOperationException();
            }

            @Override
            public Flux<ChatResponse> stream(Prompt prompt) {
                return pieces;
            }
        }).build();
        ModelStream stream = new ModelStream(Duration.ofSeconds(5), new SpringAiRetryProperties());
        return new StreamedCall(client, stream, to, SESSION, this::now)
                .call(new Prompt(List.of(new UserMessage("Which phones are out of stock?"))));
    }

    /** Pieces handled at their time, in milliseconds after the call started; the end comes at the last one's. */
    private Flux<ChatResponse> timed(Object... millisAndText) {
        List<ChatResponse> pieces = new ArrayList<>();
        for (int i = 0; i < millisAndText.length; i += 2) {
            times.add(Duration.ofMillis(((Number) millisAndText[i]).longValue()).toNanos());
            pieces.add(piece(0, (String) millisAndText[i + 1]));
        }
        return Flux.fromIterable(pieces);
    }

    // Scenario: An answer streams, then is saved
    @Test
    void theTextSoFarGoesOutAtMostEvery100MillisecondsAndWhollyAtTheEnd() {
        ChatResponse reply = call(publisher, timed(0, "The ", 40, "refund ", 120, "was ", 150, "sent."));

        assertThat(published).containsExactly("The ", "The refund was ", "The refund was sent.");
        assertThat(reply.getResult().getOutput().getText()).isEqualTo("The refund was sent.");
    }

    @Test
    void theLastTextIsNotSentTwice() {
        call(publisher, timed(0, "The ", 200, "refund."));

        assertThat(published).containsExactly("The ", "The refund.");
    }

    // Scenario: A reply of tool calls only
    @Test
    void aReplyOfToolCallsOnlySendsNoText() {
        ChatResponse reply = call(publisher, Flux.just(piece(0, "",
                new AssistantMessage.ToolCall("a", "function", "getDate", "{}"))));

        assertThat(published).isEmpty();
        assertThat(reply.getResult().getOutput().getToolCalls()).hasSize(1);
    }

    // Scenario: A stream that fails after some text
    @Test
    void aStreamThatFailsAfterSomeTextFailsTheCall() {
        Flux<ChatResponse> breaks = Flux.concat(timed(0, "The "), Flux.error(new IllegalStateException("cut")));

        assertThatThrownBy(() -> call(publisher, breaks)).isInstanceOf(IllegalStateException.class).hasMessage("cut");
        assertThat(published).containsExactly("The ");
    }

    @Test
    void aPublisherThatFailsDoesNotStopTheCall() {
        GeneratedMessagePublisher failing = mock(GeneratedMessagePublisher.class);
        doThrow(new IllegalStateException("gone")).when(failing).publishText(any(), anyString());

        ChatResponse reply = call(failing, timed(0, "The ", 200, "refund."));

        assertThat(reply.getResult().getOutput().getText()).isEqualTo("The refund.");
    }

}
