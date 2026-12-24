package com.thinkxecai.agent;

import com.thinkxecai.mapper.ChatRunMapper;
import com.thinkxecai.model.vo.ChatMessageVO;
import com.thinkxecai.service.GeneratedMessageService;
import com.thinkxecai.service.ServiceTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** A start marks the chat runs left unfinished before it interrupted, and only those (ADR 102). */
class ChatRunRecoveryTest extends ServiceTestSupport {

    @Autowired
    private ChatRunMapper chatRunMapper;

    @Autowired
    private GeneratedMessageService generatedMessageService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoBean
    private GeneratedMessagePublisher publisher;

    private UUID agent;

    @BeforeEach
    void anAgent() {
        agent = insertAgent("Helper");
    }

    /** A start, read now, as when the backend starts. */
    private ChatRunRecovery startNow() {
        return new ChatRunRecovery(chatRunMapper, generatedMessageService, publisher, transactionManager);
    }

    /**
     * A question with its queued run, queued {@code seconds} from now: a test runs in one transaction, where now()
     * does not move, so a run before or after the start is placed there.
     */
    private UUID question(UUID session, String text, int seconds) {
        UUID message = jdbcTemplate.queryForObject("INSERT INTO chat_message (session_id, role, content) "
                + "VALUES (?, 'user', ?) RETURNING id", UUID.class, session, text);
        queueChatRun(session, message);
        jdbcTemplate.update("UPDATE chat_run SET queued_at = now() + make_interval(secs => ?) WHERE message_id = ?",
                seconds, message);
        return message;
    }

    private List<Map<String, Object>> messages(UUID session) {
        return jdbcTemplate.queryForList("SELECT role, content, metadata FROM chat_message WHERE session_id = ? "
                + "ORDER BY created_at, role = 'assistant'", session);
    }

    @Test
    void aRunLeftQueuedOrRunningIsInterruptedAndItsSessionEndsWithTheNotice() {
        UUID first = insertChatSession(agent, "first");
        UUID second = insertChatSession(agent, "second");
        UUID queued = question(first, "Where is my refund?", -120);
        UUID running = question(second, "Why was I charged twice?", -60);
        chatRunMapper.start(running);

        startNow().recover();

        for (UUID message : List.of(queued, running)) {
            Map<String, Object> run = chatRun(message);
            assertThat(run.get("status")).isEqualTo("INTERRUPTED");
            assertThat(run.get("outcome")).isNull();
            assertThat(run.get("ended")).isEqualTo(true);
        }
        for (UUID session : List.of(first, second)) {
            List<Map<String, Object>> rows = messages(session);
            assertThat(rows).hasSize(2);
            assertThat(rows.get(1).get("role")).isEqualTo("assistant");
            assertThat(rows.get(1).get("content")).isEqualTo(
                    "The agent could not finish this request: the backend stopped during this run.");
            assertThat(rows.get(1).get("metadata")).isNull();
        }
        // Oldest first, each notice published once it is saved.
        InOrder order = inOrder(publisher);
        ArgumentCaptor<ChatMessageVO> notice = ArgumentCaptor.forClass(ChatMessageVO.class);
        order.verify(publisher).publish(eq(first), notice.capture());
        order.verify(publisher).publish(eq(second), notice.capture());
        assertThat(notice.getAllValues()).extracting(ChatMessageVO::getContent)
                .containsOnly(AgentNotices.BACKEND_STOPPED);
    }

    @Test
    void aRunQueuedAfterTheStartIsNotMarked() {
        UUID session = insertChatSession(agent, "chat");
        ChatRunRecovery recovery = startNow();
        UUID message = question(session, "Sent while the backend starts", 1);

        recovery.recover();

        assertThat(chatRun(message).get("status")).isEqualTo("QUEUED");
        assertThat(messages(session)).hasSize(1);
        verify(publisher, never()).publish(any(), any());
    }

    @Test
    void anEndedRunKeepsItsEndingAndIsNotToldAgain() {
        UUID session = insertChatSession(agent, "chat");
        UUID message = question(session, "Where is my refund?", -60);
        chatRunMapper.checkpoint(message, 1, "ANSWERED");

        startNow().recover();

        Map<String, Object> run = chatRun(message);
        assertThat(run.get("status")).isEqualTo("ENDED");
        assertThat(run.get("outcome")).isEqualTo("ANSWERED");
        assertThat(messages(session)).hasSize(1);
        verify(publisher, never()).publish(any(), any());
    }

    @Test
    void aRunMarkedOnceIsNotMarkedOrToldAgainAtTheNextStart() {
        UUID session = insertChatSession(agent, "chat");
        UUID message = question(session, "Where is my refund?", -60);
        startNow().recover();

        startNow().recover();

        assertThat(chatRun(message).get("status")).isEqualTo("INTERRUPTED");
        assertThat(messages(session)).hasSize(2);
    }
}
