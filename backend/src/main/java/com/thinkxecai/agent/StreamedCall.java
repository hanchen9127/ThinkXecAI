package com.thinkxecai.agent;

import com.thinkxecai.agent.model.ModelStream;
import com.thinkxecai.agent.model.StreamedReply;
import com.thinkxecai.agent.model.ToolCallMarkup;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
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
    private final boolean endsWithFinish;
    private final ToolCallMarkup markup;

    /**
     * @param endsWithFinish the model's whole stream carries a finish reason: one without was cut short
     * @param markup         markers of tool calls written as text: the text so far is published only up to one
     */
    StreamedCall(ChatClient streamClient, ModelStream modelStream, GeneratedMessagePublisher publisher, UUID sessionId,
                 LongSupplier nanos, boolean endsWithFinish, ToolCallMarkup markup) {
        this.streamClient = streamClient;
        this.modelStream = modelStream;
        this.publisher = publisher;
        this.sessionId = sessionId;
        this.nanos = nanos;
        this.endsWithFinish = endsWithFinish;
        this.markup = markup;
    }

    /** @return whether a reply without tool calls wrote its calls as text instead (ADR 106) */
    boolean writesToolCallsAsText(AssistantMessage reply) {
        return !reply.hasToolCalls() && markup.foundIn(reply.getText());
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
        if (endsWithFinish && !StreamedReply.finished(pieces)) {
            // A body closed before its last piece ends the stream as if whole: its text or a call may be cut.
            throw new IllegalStateException("The stream ended without a finish reason");
        }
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
                publishIfChanged(now, markup.shown(text.toString()));
            }
        }

        /** The whole text has arrived, so only a whole marker is cut from it. */
        void finish() {
            publishIfChanged(nanos.getAsLong(), markup.cut(text.toString()));
        }

        private void publishIfChanged(long now, String soFar) {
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
