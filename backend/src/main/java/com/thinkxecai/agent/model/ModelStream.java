package com.thinkxecai.agent.model;

import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.retry.autoconfigure.SpringAiRetryProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;
import reactor.util.retry.Retry;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/**
 * A streamed model call with the plain call's limits, for every model (ADR 103): it fails when no piece arrives for
 * {@code thinkxecai.chat.read-timeout}, before the first piece or between two, and it is tried again with
 * {@code spring.ai.retry.*}'s attempts and waits, for a {@linkplain TransientModelFailures transient} failure only,
 * and only while none of its pieces has arrived: a reply already partly shown is never started over. The call is
 * read on another thread, so a model that blocks while it reads (Gemini's SDK) still lets the timeout end the wait.
 */
@Component
public class ModelStream {

    private final Duration gap;
    private final int maxAttempts;
    private final Duration firstWait;
    private final double multiplier;
    private final Duration maxWait;

    public ModelStream(@Value("${thinkxecai.chat.read-timeout}") Duration gap, SpringAiRetryProperties retry) {
        this.gap = gap;
        this.maxAttempts = retry.getMaxAttempts();
        this.firstWait = retry.getBackoff().getInitialInterval();
        this.multiplier = retry.getBackoff().getMultiplier();
        this.maxWait = retry.getBackoff().getMaxInterval();
    }

    /** @param call starts one attempt; it is called again for each retry */
    public Flux<ChatResponse> stream(Supplier<Flux<ChatResponse>> call) {
        return Flux.defer(() -> {
            AtomicBoolean started = new AtomicBoolean();
            return Flux.defer(call)
                    .subscribeOn(Schedulers.boundedElastic())
                    .timeout(gap)
                    .doOnNext(piece -> started.set(true))
                    .retryWhen(Retry.backoff(maxAttempts - 1L, firstWait)
                            .multiplier(multiplier)
                            .maxBackoff(maxWait)
                            .jitter(0)
                            .filter(failure -> !started.get() && TransientModelFailures.isTransient(failure))
                            .onRetryExhaustedThrow((spec, signal) -> signal.failure()));
        });
    }

}
