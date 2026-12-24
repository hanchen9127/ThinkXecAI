package com.thinkxecai.agent.model;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.retry.autoconfigure.SpringAiRetryProperties;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Flux;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A streamed call's gap timeout and retries (ADR 103), with a short gap and short waits. */
class ModelStreamTest {

    private static final Duration GAP = Duration.ofMillis(300);
    private final AtomicInteger calls = new AtomicInteger();
    private final ModelStream stream = new ModelStream(GAP, retry());

    private static SpringAiRetryProperties retry() {
        SpringAiRetryProperties retry = new SpringAiRetryProperties();
        retry.setMaxAttempts(3);
        retry.getBackoff().setInitialInterval(Duration.ofMillis(20));
        retry.getBackoff().setMultiplier(3);
        retry.getBackoff().setMaxInterval(Duration.ofMillis(200));
        return retry;
    }

    private static ChatResponse piece(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }

    private List<String> texts(Flux<ChatResponse> call) {
        return stream.stream(() -> {
            calls.incrementAndGet();
            return call;
        }).map(r -> r.getResult().getOutput().getText()).collectList().block(Duration.ofSeconds(5));
    }

    @Test
    void piecesComeThroughInOrderFromOneCall() {
        assertThat(texts(Flux.just(piece("One "), piece("phone.")))).containsExactly("One ", "phone.");
        assertThat(calls).hasValue(1);
    }

    // Scenario: A stream that stalls fails the call
    @Test
    void aStreamThatStallsAfterItsFirstPiecesFailsAndIsNotTriedAgain() {
        Flux<ChatResponse> stalls = Flux.concat(Flux.just(piece("One ")), Flux.never());

        assertThatThrownBy(() -> texts(stalls)).hasCauseInstanceOf(TimeoutException.class);
        assertThat(calls).hasValue(1);
    }

    @Test
    void aStreamWithNoFirstPieceTimesOutOnEveryAttempt() {
        long start = System.nanoTime();

        assertThatThrownBy(() -> texts(Flux.never())).hasCauseInstanceOf(TimeoutException.class);

        assertThat(calls).hasValue(3);
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isGreaterThanOrEqualTo(GAP.multipliedBy(3));
    }

    // Scenario: A server error is tried three times
    @Test
    void aServerErrorIsTriedThreeTimesWithTheConfiguredWaits() {
        long start = System.nanoTime();

        assertThatThrownBy(() -> texts(Flux.error(WebClientResponseException.create(503, "busy", null, null, null))))
                .isInstanceOf(WebClientResponseException.class);

        assertThat(calls).hasValue(3);
        // 20 ms, then 60 ms
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isGreaterThanOrEqualTo(Duration.ofMillis(80));
    }

    @Test
    void aCallThatFailsOnceThenAnswersIsTriedAgain() {
        Flux<ChatResponse> flaky = Flux.defer(() -> calls.get() == 1
                ? Flux.error(WebClientResponseException.create(502, "bad gateway", null, null, null))
                : Flux.just(piece("Answer.")));

        assertThat(texts(flaky)).containsExactly("Answer.");
        assertThat(calls).hasValue(2);
    }

    // Scenario: A client error is tried once
    @Test
    void aClientErrorIsTriedOnce() {
        assertThatThrownBy(() -> texts(Flux.error(WebClientResponseException.create(400, "bad", null, null, null))))
                .isInstanceOf(WebClientResponseException.class);
        assertThat(calls).hasValue(1);
    }

    // Scenario: A stream that breaks after its first piece is not tried again
    @Test
    void aStreamThatBreaksAfterItsFirstPieceIsNotTriedAgain() {
        Flux<ChatResponse> breaks = Flux.concat(Flux.just(piece("One ")), Flux.error(new IOException("reset")));

        assertThatThrownBy(() -> texts(breaks)).hasCauseInstanceOf(IOException.class);
        assertThat(calls).hasValue(1);
    }

}
