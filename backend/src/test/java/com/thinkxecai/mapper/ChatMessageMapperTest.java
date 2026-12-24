package com.thinkxecai.mapper;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.model.entity.ChatMessageEntity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChatMessageMapperTest extends MapperTestSupport {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    private ChatMessageMapper mapper;

    @Test
    void insertReadsBackGeneratedIdAndTimestamps() {
        ChatMessageEntity message = insert(insertChatSession(null, "s"), "user", "hello");

        assertThat(message.getId()).isNotNull();
        assertThat(message.getCreatedAt()).isNotNull();
        assertThat(message.getUpdatedAt()).isNotNull();
        assertThat(mapper.selectById(message.getId()).getContent()).isEqualTo("hello");
    }

    @Test
    void listBySessionIdReturnsOnlyThatSessionInInsertOrder() {
        UUID session = insertChatSession(null, "s");
        UUID otherSession = insertChatSession(null, "other");
        // All inserts share one test transaction; clock_timestamp() still keeps them in order.
        insert(session, "user", "first");
        insert(otherSession, "user", "not mine");
        insert(session, "assistant", "second");
        insert(session, "tool", "third");

        List<String> contents = contents(mapper.listBySessionId(session));

        assertThat(contents).containsExactly("first", "second", "third");
    }

    @Test
    void selectRecentReturnsTheLatestMessagesOldestFirst() {
        UUID session = insertChatSession(null, "s");
        IntStream.rangeClosed(1, 15).forEach(i -> insert(session, "user", "m" + i));

        List<String> recent = contents(mapper.selectRecentBySessionId(session, 10));

        assertThat(recent).containsExactly("m6", "m7", "m8", "m9", "m10", "m11", "m12", "m13", "m14", "m15");
    }

    @Test
    void selectRecentReturnsOnlyThatSessionsMessages() {
        // the agent's memory must never include another chat's messages, even newer ones
        UUID session = insertChatSession(null, "s");
        UUID other = insertChatSession(null, "other");
        insert(session, "user", "mine 1");
        insert(other, "user", "theirs 1");
        insert(session, "assistant", "mine 2");
        insert(other, "user", "theirs 2");

        assertThat(contents(mapper.selectRecentBySessionId(session, 10))).containsExactly("mine 1", "mine 2");
    }

    @Test
    void selectRecentWithLimitAboveRowCountReturnsAllMessages() {
        UUID session = insertChatSession(null, "s");
        insert(session, "user", "m1");
        insert(session, "assistant", "m2");
        insert(session, "user", "m3");

        assertThat(contents(mapper.selectRecentBySessionId(session, 10))).containsExactly("m1", "m2", "m3");
    }

    @Test
    void metadataRoundTripsByJsonContentAndNullStaysNull() throws Exception {
        UUID session = insertChatSession(null, "s");
        String metadata = "{\"toolCalls\":[{\"id\":\"call-1\",\"type\":\"function\",\"name\":\"getDate\",\"arguments\":\"{}\"}]}";
        ChatMessageEntity withMetadata = insert(session, "assistant", "", metadata);
        ChatMessageEntity withoutMetadata = insert(session, "user", "hi");

        assertThat(JSON.readTree(mapper.selectById(withMetadata.getId()).getMetadata()))
                .isEqualTo(JSON.readTree(metadata));
        assertThat(mapper.selectById(withoutMetadata.getId()).getMetadata()).isNull();
    }

    @Test
    void deletingASessionDeletesItsMessages() {
        UUID session = insertChatSession(null, "s");
        insert(session, "user", "m1");
        insert(session, "assistant", "m2");

        jdbcTemplate.update("DELETE FROM chat_session WHERE id = ?", session);

        assertThat(mapper.listBySessionId(session)).isEmpty();
    }

    @Test
    void deleteByIdRemovesTheRow() {
        ChatMessageEntity message = insert(insertChatSession(null, "s"), "user", "temporary");

        assertThat(mapper.deleteById(message.getId())).isEqualTo(1);
        assertThat(mapper.selectById(message.getId())).isNull();
    }

    @Test
    void unknownRoleIsRejectedByTheDatabase() {
        // Last statement on purpose: a failed statement aborts the rest of the test transaction.
        UUID session = insertChatSession(null, "s");

        assertThatThrownBy(() -> insert(session, "moderator", "not a valid role"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void selectTurnTakesTheLatestUpToTheTriggerAndTheNewestRunOutputAfterIt() {
        UUID session = insertChatSession(null, "s");
        insert(session, "user", "old 1");
        insert(session, "assistant", "old 2");
        insert(session, "user", "q1");
        UUID trigger = insert(session, "user", "q2").getId();
        for (int i = 1; i <= 5; i++) {
            insert(session, "assistant", "run1 " + i);
        }
        insert(session, "user", "q3");

        // limit 3 counts only up to the trigger; the earlier run's rows come on top, newest 4 of them;
        // q3 is left to its own run
        assertThat(contents(mapper.selectTurnBySessionId(session, trigger, 3, 4))).containsExactly(
                "old 2", "q1", "q2", "run1 2", "run1 3", "run1 4", "run1 5");
    }

    // ADR 103: a run's memory is in the order saved, even when the clock stepped back between two saves
    @Test
    void recentAndTurnFollowTheOrderSavedWhenTimesRunBackwards() {
        UUID session = insertChatSession(null, "s");
        insert(session, "user", "q1");
        insert(session, "assistant", "a1");
        UUID trigger = insert(session, "user", "q2").getId();
        insert(session, "assistant", "run 1");
        insert(session, "assistant", "run 2");
        // Each later message an hour earlier than the one before it.
        jdbcTemplate.update("UPDATE chat_message SET created_at = TIMESTAMP '2026-01-01' - seq * INTERVAL '1 hour' "
                + "WHERE session_id = ?", session);

        assertThat(contents(mapper.selectRecentBySessionId(session, 3))).containsExactly("q2", "run 1", "run 2");
        assertThat(contents(mapper.selectTurnBySessionId(session, trigger, 2, 1)))
                .containsExactly("a1", "q2", "run 2");
    }

    @Test
    void selectTurnOfAMissingOrForeignTriggerIsEmpty() {
        UUID session = insertChatSession(null, "s");
        UUID other = insertChatSession(null, "other");
        insert(session, "user", "mine");
        UUID foreign = insert(other, "user", "theirs").getId();

        assertThat(mapper.selectTurnBySessionId(session, UUID.randomUUID(), 10, 10)).isEmpty();
        assertThat(mapper.selectTurnBySessionId(session, foreign, 10, 10)).isEmpty();
    }

    // Scenario: A user message and its run's reply (ADR 103)
    @Test
    void eachSavedMessageTakesItsSessionsNextNumber() {
        UUID session = insertChatSession(null, "s");
        UUID other = insertChatSession(null, "other");

        ChatMessageEntity question = insert(session, "user", "q");
        ChatMessageEntity elsewhere = insert(other, "user", "not mine");
        ChatMessageEntity reply = insert(session, "assistant", "a");

        assertThat(question.getSeq()).isEqualTo(1);
        assertThat(reply.getSeq()).isEqualTo(2);
        assertThat(elsewhere.getSeq()).as("each session counts on its own").isEqualTo(1);
        assertThat(mapper.selectById(reply.getId()).getSeq()).isEqualTo(2);
    }

    // Scenario: Numbers after a deletion (ADR 103)
    @Test
    void aDeletedMessagesNumberIsNeverGivenAgain() {
        UUID session = insertChatSession(null, "s");
        insert(session, "user", "1");
        insert(session, "assistant", "2");
        insert(session, "user", "3");
        mapper.deleteById(insert(session, "assistant", "4").getId());

        assertThat(insert(session, "user", "5").getSeq()).isEqualTo(5);
    }

    // Scenario: Listing the messages after a number (ADR 103)
    @Test
    void listAfterReturnsOnlyLaterMessagesOfThatSessionInNumberOrder() {
        UUID session = insertChatSession(null, "s");
        UUID other = insertChatSession(null, "other");
        insert(session, "user", "1");
        insert(session, "assistant", "2");
        insert(other, "user", "not mine");
        insert(other, "user", "not mine either");
        insert(session, "user", "3");
        insert(session, "assistant", "4");

        assertThat(contents(mapper.listBySessionIdAfter(session, 2))).containsExactly("3", "4");
        assertThat(contents(mapper.listBySessionIdAfter(session, 0))).containsExactly("1", "2", "3", "4");
        assertThat(mapper.listBySessionIdAfter(session, 4)).isEmpty();
    }

    // ADR 103: the runtime, evaluation and scoring read a session in the order saved, as the API lists it
    @Test
    void listBySessionIdIsInTheOrderSavedEvenWhenTimesSayOtherwise() {
        UUID session = insertChatSession(null, "s");
        ChatMessageEntity first = insert(session, "user", "first");
        insert(session, "assistant", "second");
        jdbcTemplate.update("UPDATE chat_message SET created_at = created_at + interval '1 hour' WHERE id = ?",
                first.getId());

        assertThat(contents(mapper.listBySessionId(session))).containsExactly("first", "second");
    }

    private ChatMessageEntity insert(UUID sessionId, String role, String content) {
        return insert(sessionId, role, content, null);
    }

    private ChatMessageEntity insert(UUID sessionId, String role, String content, String metadata) {
        ChatMessageEntity message = ChatMessageEntity.builder()
                .sessionId(sessionId).role(role).content(content).metadata(metadata).build();
        mapper.insert(message);
        return message;
    }

    private static List<String> contents(List<ChatMessageEntity> messages) {
        return messages.stream().map(ChatMessageEntity::getContent).toList();
    }

}
