package com.thinkxecai.service;

import com.thinkxecai.conditions.CaseConditions;
import com.thinkxecai.conditions.ConditionChange;
import com.thinkxecai.conditions.ConditionEntry;
import com.thinkxecai.conditions.ConditionFields;
import com.thinkxecai.conditions.ConditionReading;
import com.thinkxecai.datatool.ConditionField;
import com.thinkxecai.exception.ChatSessionGoneException;
import com.thinkxecai.mapper.ChatMessageMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Scenarios of "Every change is kept in the session's change log", against the database. */
class CaseConditionServiceTest extends ServiceTestSupport {

    private static final ConditionFields FIELDS = ConditionFields.forAgent(List.of(
            ConditionField.scope("accountId", "The account."),
            ConditionField.scope("environment", "Where.", List.of("sandbox", "production")),
            ConditionField.id("paymentId", "A payment.")));

    @Autowired
    private CaseConditionService service;

    @Autowired
    private ChatMessageMapper chatMessageMapper;

    private UUID session;

    @BeforeEach
    void createSession() {
        session = insertChatSession(insertAgent("Helper"), "chat");
    }

    // Scenario: Rows of a correction
    @Test
    void aCorrectionIsStoredWithTheValueItReplacedAndTheIdItCleared() {
        record("Payment pay_A1 in sandbox for acct_7.",
                Map.of("accountId", "acct_7", "environment", "sandbox"), Map.of("paymentId", List.of("pay_A1")));
        UUID second = userSays("Sorry, it is production.");

        ConditionReading reading = service.record(session, second, FIELDS,
                Optional.of(given(Map.of("environment", "production"), Map.of())));

        assertThat(reading.failed()).isFalse();
        assertThat(reading.scopeChanged()).isTrue();
        assertThat(reading.cleared()).containsExactly(ConditionChange.clear("paymentId", "pay_A1"));
        assertThat(jdbcTemplate.queryForList("SELECT c.field || ' ' || c.action || ' ' || c.value || ' ' "
                + "|| coalesce(c.replaces, '-') FROM session_condition c JOIN condition_extraction e "
                + "ON e.id = c.extraction_id WHERE e.message_id = ? ORDER BY c.position", String.class, second))
                .containsExactly("environment SET production sandbox", "paymentId CLEAR pay_A1 -");
        assertThat(service.current(session).values()).isEqualTo(Map.of("accountId", "acct_7",
                "environment", "production"));
        assertThat(service.current(session).ids()).isEmpty();
    }

    @Test
    void theCurrentConditionsReplayTheLogInOrder() {
        record("first", Map.of("accountId", "acct_7"), Map.of("paymentId", List.of("pay_A1")));
        record("second", Map.of(), Map.of("paymentId", List.of("pay_B2")));
        record("third", Map.of("accountId", "acct_8"), Map.of("paymentId", List.of("pay_B2")));

        CaseConditions current = service.current(session);

        assertThat(current.values()).isEqualTo(Map.of("accountId", "acct_8"));
        assertThat(current.ids().get("paymentId")).containsExactly("pay_B2");
    }

    // Scenario: The model fails (stored)
    @Test
    void aFailedExtractionIsStoredWithoutRowsAndKeepsTheConditions() {
        record("first", Map.of("accountId", "acct_7"), Map.of());
        UUID second = userSays("second");

        ConditionReading reading = service.record(session, second, FIELDS, Optional.empty());

        assertThat(reading.failed()).isTrue();
        assertThat(reading.changes()).isEmpty();
        assertThat(reading.conditions().values()).isEqualTo(Map.of("accountId", "acct_7"));
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM condition_extraction WHERE message_id = ?",
                String.class, second)).isEqualTo("FAILED");
    }

    @Test
    void aMessageReadTwiceKeepsItsFirstExtraction() {
        UUID first = record("first", Map.of("accountId", "acct_7"), Map.of());

        ConditionReading again = service.record(session, first, FIELDS,
                Optional.of(given(Map.of("accountId", "acct_9"), Map.of())));

        assertThat(again.conditions().values()).isEqualTo(Map.of("accountId", "acct_7"));
        assertThat(again.changes()).extracting(ConditionChange::value).containsExactly("acct_7");
        assertThat(countRows("condition_extraction", "session_id = ?", session)).isEqualTo(1);
    }

    @Test
    void theListGivesEachExtractionWithTheConditionsAfterIt() {
        UUID first = record("first", Map.of("accountId", "acct_7", "environment", "sandbox"), Map.of());
        UUID failed = userSays("unreadable");
        service.record(session, failed, FIELDS, Optional.empty());
        UUID third = record("third", Map.of("environment", "production"), Map.of());

        List<ConditionEntry> entries = service.listBySession(session);

        assertThat(entries).extracting(ConditionEntry::messageId).containsExactly(first, failed, third);
        assertThat(entries).extracting(ConditionEntry::failed).containsExactly(false, true, false);
        assertThat(entries.get(1).after().values()).isEqualTo(Map.of("accountId", "acct_7", "environment", "sandbox"));
        assertThat(entries.get(2).changes()).containsExactly(
                ConditionChange.set("environment", ConditionField.Kind.SCOPE, "production", "sandbox"));
        assertThat(entries.get(2).after().values()).containsEntry("environment", "production");
    }

    // Scenario: A deleted session
    @Test
    void deletingTheSessionDeletesItsExtractionsAndRows() {
        record("first", Map.of("accountId", "acct_7"), Map.of("paymentId", List.of("pay_A1")));

        jdbcTemplate.update("DELETE FROM chat_session WHERE id = ?", session);

        assertThat(countRows("condition_extraction", "session_id = ?", session)).isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM session_condition c WHERE NOT EXISTS "
                + "(SELECT 1 FROM condition_extraction e WHERE e.id = c.extraction_id)", Long.class)).isZero();
    }

    @Test
    void aSessionThatIsGoneIsReported() {
        UUID message = userSays("first");
        jdbcTemplate.update("DELETE FROM chat_session WHERE id = ?", session);

        assertThatThrownBy(() -> service.record(session, message, FIELDS, Optional.of(given(Map.of(), Map.of()))))
                .isInstanceOf(ChatSessionGoneException.class);
    }

    @Test
    void theIdsOfOneKindKeepTheOrderTheMessageGaveThem() {
        record("two payments", Map.of(), Map.of("paymentId", List.of("pay_2", "pay_1")));

        assertThat(service.current(session).ids().get("paymentId")).containsExactly("pay_2", "pay_1");
        assertThat(service.listBySession(session).get(0).after().ids().get("paymentId"))
                .containsExactly("pay_2", "pay_1");
    }

    // Scenario: A message deleted while it is read
    @Test
    void aMessageDeletedBeforeItsReadingIsSavedStoresNothing() {
        record("first", Map.of("accountId", "acct_7"), Map.of());
        UUID gone = userSays("second");
        jdbcTemplate.update("DELETE FROM chat_message WHERE id = ?", gone);

        ConditionReading reading = service.record(session, gone, FIELDS,
                Optional.of(given(Map.of("accountId", "acct_8"), Map.of())));

        assertThat(reading.changes()).isEmpty();
        assertThat(reading.failed()).isFalse();
        assertThat(reading.conditions().values()).isEqualTo(Map.of("accountId", "acct_7"));
        assertThat(countRows("condition_extraction", "session_id = ?", session)).isEqualTo(1);
    }

    // Scenario: Deleting a message undoes what it gave
    @Test
    void deletingAMessageUndoesWhatItGaveAndClearedIdsComeBack() {
        record("first", Map.of("environment", "sandbox"), Map.of("paymentId", List.of("pay_A1")));
        UUID correction = record("second", Map.of("environment", "production"), Map.of());
        assertThat(service.current(session).ids()).isEmpty();

        // Through the mapper, as the chat does: a delete by plain SQL would leave this transaction's cached reads.
        chatMessageMapper.deleteById(correction);

        assertThat(service.current(session).values()).isEqualTo(Map.of("environment", "sandbox"));
        assertThat(service.current(session).ids().get("paymentId")).containsExactly("pay_A1");
        assertThat(service.listBySession(session)).hasSize(1);
    }

    private UUID record(String text, Map<String, String> values, Map<String, List<String>> ids) {
        UUID message = userSays(text);
        service.record(session, message, FIELDS, Optional.of(given(values, ids)));
        return message;
    }

    private UUID userSays(String text) {
        return jdbcTemplate.queryForObject("INSERT INTO chat_message (session_id, role, content) VALUES (?, 'user', ?) "
                + "RETURNING id", UUID.class, session, text);
    }

    private static ConditionFields.Extracted given(Map<String, String> values, Map<String, List<String>> ids) {
        return new ConditionFields.Extracted(values, ids, List.of());
    }

}
