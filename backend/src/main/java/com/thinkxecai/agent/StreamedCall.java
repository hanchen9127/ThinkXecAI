package com.thinkxecai.agent;

import com.thinkxecai.agent.model.ModelStream;
import com.thinkxecai.agent.model.StreamedReply;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.lang.Nullable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * A chat run's model call, streamed (ADR 103): the pieces go through {@link ModelStream}'s limits and are joined by
 * {@link StreamedReply} into the reply a plain call would give, which the runtime then checks, saves and remembers as
 * before. While the call streams, the text so far is published, at most once every {@link #INTERVAL} and once more
 * at the end when it changed since; a call whose pieces carry no text publishes none. Publishing is best effort, like
 * saved messages' (ISSUE-007). A stream that fails, even after some text, fails the call, and nothing of it is saved.
 */
@Slf4j
class StreamedCall {

    static final Duration INTERVAL = Duration.ofMillis(100);

    private final ChatClient streamClient;
    private final ModelStream modelStream;
    private final GeneratedMessagePublisher publisher;
    private final UUID sessionId;
    private final LongSupplier nanos;

    StreamedCall(ChatClient streamClient, ModelStream modelStream, GeneratedMessagePublisher publisher, UUID sessionId,
                 LongSupplier nanos) {
        this.streamClient = streamClient;
        this.modelStream = modelStream;
        this.publisher = publisher;
        this.sessionId = sessionId;
        this.nanos = nanos;
    }

    /** @return the joined reply, or null when the stream carried none */
    @Nullable
    ChatResponse call(Prompt prompt) {
        List<ChatResponse> pieces = new ArrayList<>();
        Progress progress = new Progress();
        modelStream.stream(() -> streamClient.prompt(prompt).stream().chatResponse())
                .doOnNext(piece -> {
                    pieces.add(piece);
                    progress.add(piece);
                })
                .blockLast();
        progress.finish();
        return StreamedReply.join(pieces);
    }

    /** The text so far, and what was last published of it. */
    private final class Progress {
        private final StringBuilder text = new StringBuilder();
        private String published = "";
        private long publishedAt;
        private boolean any;

        void add(ChatResponse piece) {
            for (Generation generation : piece.getResults()) {
                if (generation.getOutput() != null && generation.getOutput().getText() != null) {
                    text.append(generation.getOutput().getText());
                }
            }
            long now = nanos.getAsLong();
            if (!any || now - publishedAt >= INTERVAL.toNanos()) {
                publishIfChanged(now);
            }
        }

        void finish() {
            publishIfChanged(nanos.getAsLong());
        }

        private void publishIfChanged(long now) {
            String soFar = text.toString();
            if (soFar.isEmpty() || soFar.equals(published)) {
                return;
            }
            any = true;
            published = soFar;
            publishedAt = now;
            try {
                publisher.publishText(sessionId, soFar);
            } catch (RuntimeException e) {
                log.warn("Publishing the text so far of session {} failed: {}", sessionId, e.getClass().getName());
            }
        }
    }

}
