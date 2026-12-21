package com.thinkxecai.agent;

import com.thinkxecai.agent.tool.RunClock;
import com.thinkxecai.exception.ChatSessionGoneException;
import com.thinkxecai.model.vo.ChatMessageVO;
import com.thinkxecai.service.GeneratedMessageService;
import jakarta.annotation.Nullable;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Runs an agent for a session once and makes sure the session learns how it ended: a run that cannot
 * finish saves a notice with a generic reason (ADR 043). A chat's run never throws, since nobody waits for it; an
 * evaluation waits, and is told the ending (ADR 097).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AgentRunner {

    private final AgentRuntimeFactory agentRuntimeFactory;
    private final GeneratedMessageService generatedMessageService;
    private final GeneratedMessagePublisher publisher;

    /**
     * @param messageId     the user message the run answers (ADR 046)
     * @param stopRequested true once the user stopped the session's runs (ADR 060)
     */
    public void run(UUID agentId, UUID sessionId, UUID messageId, BooleanSupplier stopRequested) {
        try {
            run(agentId, sessionId, () -> agentRuntimeFactory.create(agentId, sessionId, messageId), stopRequested);
        } catch (ChatSessionGoneException e) {
            log.info("Agent {} stopped: session {} was deleted", agentId, sessionId);
        }
    }

    /**
     * How a run ended.
     *
     * @param outcome null when the run failed
     * @param notice  what the session was told, the reason when the run failed; null when the run's own reply ended it
     */
    public record Ending(@Nullable AgentRuntime.Outcome outcome, @Nullable String notice) {
    }

    /**
     * Runs an evaluation case's question as a chat's run, at the time of {@code runClock}, and says how it ended
     * (ADR 097).
     *
     * @throws ChatSessionGoneException if the session was deleted meanwhile
     */
    public Ending runForEvaluation(UUID agentId, UUID sessionId, UUID messageId, RunClock runClock,
                                   BooleanSupplier stopRequested) {
        return run(agentId, sessionId, () -> agentRuntimeFactory.create(agentId, sessionId, messageId, runClock),
                stopRequested);
    }

    private Ending run(UUID agentId, UUID sessionId, Supplier<AgentRuntime> start, BooleanSupplier stopRequested) {
        log.info("Agent {} runs for session {}", agentId, sessionId);
        try {
            AgentRuntime runtime = start.get();
            AgentRuntime.Outcome outcome = runtime.run(stopRequested);
            log.info("Agent {} in session {} ended: {}", agentId, sessionId, outcome);
            return ended(sessionId, outcome, switch (outcome) {
                case MAX_STEPS -> AgentNotices.MAX_STEPS;
                case MODEL_CALLS -> AgentNotices.modelCalls(runtime.maxModelCalls());
                case STOPPED -> AgentNotices.STOPPED;
                // A run that asked the user saved its question as its reply (ADR 096): nothing to add.
                case ANSWERED, TERMINATED, ASKED_USER -> null;
            });
        } catch (ChatSessionGoneException e) {
            throw e;
        } catch (AgentRunFailure e) {
            log.warn("Agent {} in session {} failed: {}", agentId, sessionId, e.getMessage(), e);
            return ended(sessionId, null, e.notice());
        } catch (RuntimeException e) {
            log.error("Agent {} in session {} failed unexpectedly", agentId, sessionId, e);
            return ended(sessionId, null, AgentNotices.UNEXPECTED);
        }
    }

    private Ending ended(UUID sessionId, AgentRuntime.Outcome outcome, String notice) {
        if (notice != null) {
            notify(sessionId, notice);
        }
        return new Ending(outcome, notice);
    }

    /** Saves and delivers a notice; if even that fails there is nothing left to tell, so it is logged. */
    public void notify(UUID sessionId, String notice) {
        try {
            for (ChatMessageVO saved : generatedMessageService.save(sessionId, List.of(GeneratedMessages.notice(notice)))) {
                try {
                    publisher.publish(sessionId, saved);
                } catch (RuntimeException e) {
                    log.warn("Delivering notice {} of session {} failed", saved.getId(), sessionId, e);
                }
            }
        } catch (ChatSessionGoneException e) {
            log.info("Notice not saved: session {} was deleted", sessionId);
        } catch (RuntimeException e) {
            log.error("Notice not saved for session {}", sessionId, e);
        }
    }

}
