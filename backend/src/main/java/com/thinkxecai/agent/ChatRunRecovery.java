package com.thinkxecai.agent;

import com.thinkxecai.exception.ChatSessionGoneException;
import com.thinkxecai.mapper.ChatRunMapper;
import com.thinkxecai.model.entity.ChatRunEntity;
import com.thinkxecai.model.vo.ChatMessageVO;
import com.thinkxecai.service.GeneratedMessageService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Tells each session whose chat run the backend left unfinished that it stopped (ADR 102). A run lives in memory
 * only while it works, so after a start nothing can be running from before it: every run queued before the start
 * and still queued or running is marked interrupted, with its notice, oldest first. Nothing is run again by itself;
 * the user's Try again sends the question anew.
 */
@Slf4j
@Component
public class ChatRunRecovery implements ApplicationRunner {

    private final ChatRunMapper chatRunMapper;
    private final GeneratedMessageService generatedMessageService;
    private final GeneratedMessagePublisher publisher;
    private final TransactionTemplate transaction;

    /**
     * Read when this bean is created, before the web server opens: a message posted after it is queued later and
     * is never marked, however long the check takes.
     */
    private final LocalDateTime start;

    public ChatRunRecovery(ChatRunMapper chatRunMapper, GeneratedMessageService generatedMessageService,
                           GeneratedMessagePublisher publisher, PlatformTransactionManager transactionManager) {
        this.chatRunMapper = chatRunMapper;
        this.generatedMessageService = generatedMessageService;
        this.publisher = publisher;
        this.transaction = new TransactionTemplate(transactionManager);
        this.start = chatRunMapper.now();
    }

    @Override
    public void run(ApplicationArguments args) {
        recover();
    }

    /** Marks the runs left before the start interrupted; a failure is logged, and never stops the backend. */
    void recover() {
        List<ChatRunEntity> unfinished;
        try {
            unfinished = chatRunMapper.listUnfinishedQueuedBefore(start);
        } catch (RuntimeException e) {
            log.error("Unfinished chat runs could not be listed", e);
            return;
        }
        if (!unfinished.isEmpty()) {
            log.info("Marking {} chat runs interrupted by the last stop", unfinished.size());
        }
        for (ChatRunEntity run : unfinished) {
            interrupt(run);
        }
    }

    /** The notice and the status commit together; the notice is published once both are saved. */
    private void interrupt(ChatRunEntity run) {
        try {
            List<ChatMessageVO> saved = transaction.execute(status -> {
                List<ChatMessageVO> notice = generatedMessageService.save(run.getSessionId(),
                        List.of(GeneratedMessages.notice(AgentNotices.BACKEND_STOPPED)), null);
                if (chatRunMapper.interrupt(run.getMessageId()) == 0) {
                    // Ended meanwhile: its own ending stands, and the session is told nothing more.
                    status.setRollbackOnly();
                    return List.of();
                }
                return notice;
            });
            for (ChatMessageVO message : saved == null ? List.<ChatMessageVO>of() : saved) {
                try {
                    publisher.publish(run.getSessionId(), message);
                } catch (RuntimeException e) {
                    log.warn("Delivering notice {} of session {} failed", message.getId(), run.getSessionId(), e);
                }
            }
        } catch (ChatSessionGoneException e) {
            log.info("Interrupted run not told: session {} was deleted", run.getSessionId());
        } catch (RuntimeException e) {
            log.error("Chat run {} could not be marked interrupted", run.getId(), e);
        }
    }
}
