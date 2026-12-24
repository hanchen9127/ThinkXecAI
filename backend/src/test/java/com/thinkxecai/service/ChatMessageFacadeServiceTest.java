package com.thinkxecai.service;

import com.thinkxecai.event.ChatEvent;
import com.thinkxecai.exception.BizException;
import com.thinkxecai.model.ChatMessageMetadata;
import com.thinkxecai.model.ChatMessageRole;
import com.thinkxecai.model.ToolResponseMetadata;
import com.thinkxecai.model.request.CreateChatMessageRequest;
import com.thinkxecai.model.vo.ChatMessageVO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

@RecordApplicationEvents
class ChatMessageFacadeServiceTest extends ServiceTestSupport {

    @Autowired
    private ChatMessageFacadeService service;

    @Autowired
    private ApplicationEvents events;

    @Test
    void messageIsStoredAsAUserMessageAndPublishesOneEventWithTheSessionsAgent() {
        UUID agent = insertAgent("Research");
        UUID session = insertChatSession(agent, "chat");

        ChatMessageVO created = service.createChatMessage(request(session, "Hello"));

        assertThat(created.getId()).isNotNull();
        assertThat(created.getSessionId()).isEqualTo(session.toString());
        assertThat(created.getRole()).isEqualTo(ChatMessageRole.USER);
        assertThat(created.getContent()).isEqualTo("Hello");
        assertThat(created.getMetadata()).isNull();
        assertThat(created.getCreatedAt()).isNotNull();
        assertThat(countRows("chat_message", "session_id = ? AND role = 'user' AND metadata IS NULL", session)).isEqualTo(1);
        assertThat(events.stream(ChatEvent.class)).containsExactly(new ChatEvent(agent, session, UUID.fromString(created.getId())));
    }

    @Test
    void unknownSessionIsNotFoundAndPublishesNothing() {
        assertCode(404, () -> service.createChatMessage(request(UUID.randomUUID(), "Hello")));

        assertThat(events.stream(ChatEvent.class)).isEmpty();
    }

    @Test
    void sessionWithoutAgentIsAConflictAndWritesNothing() {
        UUID session = insertChatSession(null, "orphaned");

        assertCode(409, () -> service.createChatMessage(request(session, "Hello")));

        assertThat(countRows("chat_message", "session_id = ?", session)).isZero();
        assertThat(countRows("chat_run", "session_id = ?", session)).isZero();
        assertThat(events.stream(ChatEvent.class)).isEmpty();
    }

    // Scenario: A posted message is queued with its run (its QUEUED part)
    @Test
    void aMessageIsStoredWithItsQueuedRunAndRequestId() {
        UUID session = insertChatSession(insertAgent("Research"), "chat");
        UUID requestId = UUID.randomUUID();

        ChatMessageVO created = service.createChatMessage(request(session, requestId, "Hello"));

        assertThat(jdbcTemplate.queryForMap("SELECT session_id, request_id, status, outcome, steps, queued_at"
                + " FROM chat_run WHERE message_id = ?", UUID.fromString(created.getId())))
                .containsEntry("session_id", session).containsEntry("request_id", requestId)
                .containsEntry("status", "QUEUED").containsEntry("outcome", null)
                .containsEntry("steps", 0)
                .extractingByKey("queued_at").isNotNull();
    }

    // Scenario: A message sent twice
    @Test
    void theSameRequestIdAndContentReturnTheSavedMessageAndStartNoSecondRun() {
        UUID agent = insertAgent("Research");
        UUID session = insertChatSession(agent, "chat");
        UUID requestId = UUID.randomUUID();

        ChatMessageVO first = service.createChatMessage(request(session, requestId, "Hello"));
        ChatMessageVO again = service.createChatMessage(request(session, requestId, "Hello"));

        assertThat(again).usingRecursiveComparison().isEqualTo(first);
        assertThat(countRows("chat_message", "session_id = ?", session)).isEqualTo(1);
        assertThat(countRows("chat_run", "session_id = ?", session)).isEqualTo(1);
        assertThat(events.stream(ChatEvent.class)).containsExactly(new ChatEvent(agent, session, UUID.fromString(first.getId())));
    }

    // Scenario: One request id with other content
    @Test
    void theSameRequestIdWithOtherContentIsAConflictAndSavesNothing() {
        UUID session = insertChatSession(insertAgent("Research"), "chat");
        UUID requestId = UUID.randomUUID();
        service.createChatMessage(request(session, requestId, "Hello"));

        assertThatThrownBy(() -> service.createChatMessage(request(session, requestId, "Goodbye")))
                .isInstanceOf(BizException.class)
                .hasMessage("This request id was already used for another message.")
                .extracting(e -> ((BizException) e).getCode()).isEqualTo(409);

        assertThat(service.listChatMessagesBySession(session, null)).extracting(ChatMessageVO::getContent).containsExactly("Hello");
        assertThat(events.stream(ChatEvent.class)).hasSize(1);
    }

    // Scenario: One request id in two sessions
    @Test
    void oneRequestIdInTwoSessionsSavesAMessageInEach() {
        UUID agent = insertAgent("Research");
        UUID first = insertChatSession(agent, "first");
        UUID second = insertChatSession(agent, "second");
        UUID requestId = UUID.randomUUID();

        service.createChatMessage(request(first, requestId, "Hello"));
        service.createChatMessage(request(second, requestId, "Hello"));

        assertThat(countRows("chat_run", "request_id = ?", requestId)).isEqualTo(2);
        assertThat(events.stream(ChatEvent.class)).hasSize(2);
    }

    @Test
    void deletingTheMessageOrItsSessionDeletesItsRun() {
        UUID session = insertChatSession(insertAgent("Research"), "chat");
        UUID kept = UUID.fromString(service.createChatMessage(request(session, "Kept")).getId());
        UUID deleted = UUID.fromString(service.createChatMessage(request(session, "Deleted")).getId());

        service.deleteChatMessage(deleted);
        assertThat(countRows("chat_run", "message_id = ?", deleted)).isZero();
        assertThat(countRows("chat_run", "message_id = ?", kept)).isEqualTo(1);

        jdbcTemplate.update("DELETE FROM chat_session WHERE id = ?", session);
        assertThat(countRows("chat_run", "session_id = ?", session)).isZero();
    }

    // Scenario: A case's session is hidden and read-only (its messages)
    @Test
    void aSessionOfAnEvaluationRunTakesNoMessageAndLosesNone() {
        UUID session = insertEvaluationSession(insertAgent("Research"), "Q-1");
        UUID question = insertMessage(session, "user", "Which plan?", null);

        assertCode(409, () -> service.createChatMessage(request(session, "Hello")));
        assertCode(409, () -> service.deleteChatMessage(question));

        assertThat(service.listChatMessagesBySession(session, null)).extracting(ChatMessageVO::getContent)
                .containsExactly("Which plan?");
        assertThat(events.stream(ChatEvent.class)).isEmpty();
    }

    @Test
    void creatingAMessageRefreshesTheSessionsUpdatedAt() {
        UUID session = insertChatSession(insertAgent("Research"), "chat");
        LocalDateTime old = LocalDateTime.of(2026, 1, 1, 0, 0);
        jdbcTemplate.update("UPDATE chat_session SET updated_at = ? WHERE id = ?", old, session);

        service.createChatMessage(request(session, "Hello"));

        LocalDateTime updatedAt = jdbcTemplate.queryForObject(
                "SELECT updated_at FROM chat_session WHERE id = ?", LocalDateTime.class, session);
        assertThat(updatedAt).isAfter(old);
    }

    @Test
    void listReturnsTheSessionsMessagesOldestFirstWithTheirMetadata() {
        UUID session = insertChatSession(insertAgent("Research"), "chat");
        String first = service.createChatMessage(request(session, "first")).getId();
        // runtime-written rows: the API cannot create them (ADR 031)
        UUID second = insertMessage(session, "tool", "2026-10-08",
                "{\"toolResponse\":{\"id\":\"call_1\",\"name\":\"dateTool\",\"responseData\":\"2026-10-08\"}}");

        assertThat(service.listChatMessagesBySession(session, null))
                .extracting(ChatMessageVO::getId, ChatMessageVO::getRole, ChatMessageVO::getMetadata)
                .containsExactly(
                        tuple(first, ChatMessageRole.USER, null),
                        tuple(second.toString(), ChatMessageRole.TOOL, new ChatMessageMetadata(
                                null, new ToolResponseMetadata("call_1", "dateTool", "2026-10-08", null))));
    }

    // Scenario: Listing the messages after a number (ADR 103)
    @Test
    void listAfterANumberReturnsOnlyLaterMessagesWithTheirNumbers() {
        UUID session = insertChatSession(insertAgent("Research"), "chat");
        service.createChatMessage(request(session, UUID.randomUUID(), "first"));
        service.createChatMessage(request(session, UUID.randomUUID(), "second"));

        assertThat(service.listChatMessagesBySession(session, 1L))
                .extracting(m -> m.getContent() + m.getSeq()).containsExactly("second2");
        assertThat(service.listChatMessagesBySession(session, 0L)).hasSize(2);
    }

    @Test
    void aNegativeAfterIsRejected() {
        UUID session = insertChatSession(insertAgent("Research"), "chat");

        assertCode(400, () -> service.listChatMessagesBySession(session, -1L));
    }

    @Test
    void listOfUnknownSessionIsNotFound() {
        assertCode(404, () -> service.listChatMessagesBySession(UUID.randomUUID(), null));
    }

    @Test
    void deleteRemovesTheMessage() {
        UUID session = insertChatSession(null, "chat");
        UUID id = insertMessage(session, "assistant", "hi", null);

        service.deleteChatMessage(id);

        assertThat(countRows("chat_message", "id = ?", id)).isZero();
    }

    @Test
    void deleteOfUnknownIdIsNotFound() {
        assertCode(404, () -> service.deleteChatMessage(UUID.randomUUID()));
    }

    private UUID insertMessage(UUID sessionId, String role, String content, String metadata) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO chat_message (session_id, role, content, metadata) VALUES (?, ?, ?, ?::jsonb) RETURNING id",
                UUID.class, sessionId, role, content, metadata);
    }

    private static CreateChatMessageRequest request(UUID sessionId, String content) {
        return request(sessionId, UUID.randomUUID(), content);
    }

    private static CreateChatMessageRequest request(UUID sessionId, UUID requestId, String content) {
        CreateChatMessageRequest request = new CreateChatMessageRequest();
        request.setSessionId(sessionId);
        request.setRequestId(requestId);
        request.setContent(content);
        return request;
    }

    private static void assertCode(int code, Runnable call) {
        assertThatThrownBy(call::run)
                .isInstanceOfSatisfying(BizException.class, ex -> assertThat(ex.getCode()).isEqualTo(code));
    }

}
