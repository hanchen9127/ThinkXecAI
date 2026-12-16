package com.thinkxecai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.exception.ChatSessionGoneException;
import com.thinkxecai.model.RetrievalLogEntry;
import com.thinkxecai.rag.retrieval.DocumentMetadata;
import com.thinkxecai.rag.retrieval.MetadataFilter;
import com.thinkxecai.rag.retrieval.Provenance;
import com.thinkxecai.rag.retrieval.RetrievedChunk;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The retrieval log's rows as stored and listed (ADR 074, spec retrieval-log). */
class RetrievalLogServiceTest extends ServiceTestSupport {

    @Autowired
    private ObjectMapper json;

    @Autowired
    private RetrievalLogService service;

    private UUID insertUserMessage(UUID session, String content) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO chat_message (session_id, role, content) VALUES (?, 'user', ?) RETURNING id",
                UUID.class, session, content);
    }

    private static RetrievedChunk chunk(int rank, Provenance provenance) {
        return new RetrievedChunk(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "Section " + rank, List.of(),
                "Text of section " + rank + ".\n\nWith a second paragraph.", "returns.md", "Store policies", rank,
                provenance, new DocumentMetadata("policy", LocalDate.of(2026, 3, 1), null,
                        List.of("v1", "v2"), List.of("E42")));
    }

    private static RetrievalLogEntry naive(UUID session, UUID trigger, String query, List<RetrievedChunk> chunks) {
        return RetrievalLogEntry.retrieval(session, trigger, "NAIVE", "naive", query, MetadataFilter.NONE,
                List.of(UUID.randomUUID()), chunks, 42);
    }

    // Scenario: A row keeps the sections as the model saw them (round trip, provenance nulls kept)
    @Test
    void everyFieldIsStoredAndListedAsItWasRecorded() {
        UUID session = insertChatSession(insertAgent("Research"), "chat");
        UUID trigger = insertUserMessage(session, "How many days do I have to return an item?");
        List<UUID> kbIds = List.of(UUID.randomUUID(), UUID.randomUUID());
        MetadataFilter filter = new MetadataFilter(LocalDate.of(2026, 12, 3), "v2", List.of("policy"), List.of("E42"));
        List<RetrievedChunk> chunks = List.of(
                chunk(1, Provenance.dense(1)),
                chunk(2, new Provenance(2, 5, 0.031, null)));

        RetrievalLogEntry recorded = service.record(RetrievalLogEntry.retrieval(session, trigger, "NAIVE", "naive",
                "How many days do I have to return an item?", filter, kbIds, chunks, 137));

        assertThat(recorded.id()).isNotNull();
        assertThat(recorded.createdAt()).isNotNull();
        assertThat(service.listBySession(session)).singleElement().satisfies(row -> {
            assertThat(row).isEqualTo(recorded);
            assertThat(row.sessionId()).isEqualTo(session);
            assertThat(row.triggerMessageId()).isEqualTo(trigger);
            assertThat(row.kind()).isEqualTo(RetrievalLogEntry.Kind.RETRIEVAL);
            assertThat(row.mode()).isEqualTo("NAIVE");
            assertThat(row.strategy()).isEqualTo("naive");
            assertThat(row.query()).isEqualTo("How many days do I have to return an item?");
            assertThat(row.filters()).isEqualTo(filter);
            assertThat(row.kbIds()).isEqualTo(kbIds);
            assertThat(row.chunks()).isEqualTo(chunks);
            assertThat(row.chunks().get(0).provenance()).isEqualTo(new Provenance(1, null, null, null));
            assertThat(row.durationMs()).isEqualTo(137);
        });
    }

    @Test
    void theStoredJsonHoldsOnlyTheFieldsOfEachPart() throws Exception {
        UUID session = insertChatSession(insertAgent("Research"), "chat");
        RetrievedChunk section = chunk(1, Provenance.dense(1));

        service.record(naive(session, insertUserMessage(session, "q"), "q", List.of(section)));

        String filters = jdbcTemplate.queryForObject(
                "SELECT filters::text FROM retrieval_log WHERE session_id = ?", String.class, session);
        assertThat(json.readTree(filters)).isEqualTo(json.readTree(
                "{\"effectiveAt\":null,\"apiVersion\":null,\"docTypes\":[],\"errorCodes\":[]}"));
        String stored = jdbcTemplate.queryForObject(
                "SELECT chunks->0 #>> '{}' FROM retrieval_log WHERE session_id = ?", String.class, session);
        assertThat(json.readTree(stored)).isEqualTo(json.valueToTree(section));
        assertThat(json.readTree(stored).get("provenance")).isEqualTo(json.readTree(
                "{\"denseRank\":1,\"keywordRank\":null,\"fusedScore\":null,\"rerankScore\":null}"));
        assertThat(json.readTree(stored).get("metadata")).isEqualTo(json.readTree("""
                {"docType":"policy","effectiveFrom":"2026-03-01","effectiveTo":null,
                 "apiVersions":["v1","v2"],"errorCodes":["E42"]}"""));
    }

    // Scenario: A row from before the metadata was kept
    @Test
    void aRowWithoutMetadataIsListedWithNone() {
        UUID session = insertChatSession(insertAgent("Research"), "chat");
        RetrievedChunk section = chunk(1, Provenance.dense(1));
        service.record(naive(session, insertUserMessage(session, "q"), "q", List.of(section)));
        jdbcTemplate.update("UPDATE retrieval_log SET chunks = chunks #- '{0,metadata}' WHERE session_id = ?", session);

        assertThat(countRows("retrieval_log", "session_id = ? AND chunks::text LIKE '%metadata%'", session)).isZero();
        assertThat(service.listBySession(session).get(0).chunks()).singleElement().satisfies(listed -> {
            assertThat(listed.chunkId()).isEqualTo(section.chunkId());
            assertThat(listed.metadata()).isNull();
        });
    }

    // Scenario: A fixed retrieval's row (data-tool fields stay empty)
    @Test
    void aRetrievalRowLeavesTheDataToolFieldsNull() {
        UUID session = insertChatSession(insertAgent("Research"), "chat");

        RetrievalLogEntry recorded = service.record(naive(session, insertUserMessage(session, "q"), "q", List.of()));

        assertThat(recorded.toolMessageId()).isNull();
        assertThat(recorded.toolName()).isNull();
        assertThat(recorded.recordIds()).isNull();
        assertThat(countRows("retrieval_log",
                "session_id = ? AND tool_message_id IS NULL AND tool_name IS NULL AND record_ids IS NULL", session)).isOne();
    }

    // Scenario: No matching sections
    @Test
    void aRetrievalWithoutSectionsIsStoredWithAnEmptyList() {
        UUID session = insertChatSession(insertAgent("Research"), "chat");

        service.record(naive(session, insertUserMessage(session, "q"), "q", List.of()));

        assertThat(service.listBySession(session)).singleElement()
                .satisfies(row -> assertThat(row.chunks()).isEmpty());
        assertThat(countRows("retrieval_log", "session_id = ? AND chunks = '[]'::jsonb", session)).isOne();
    }

    @Test
    void aSessionsRowsAreListedOldestFirstAndNoOtherSessions() {
        UUID session = insertChatSession(insertAgent("Research"), "chat");
        UUID other = insertChatSession(insertAgent("Other"), "other");
        UUID first = insertUserMessage(session, "first");
        UUID second = insertUserMessage(session, "second");
        service.record(naive(session, first, "first", List.of()));
        service.record(naive(other, insertUserMessage(other, "elsewhere"), "elsewhere", List.of()));
        service.record(naive(session, second, "second", List.of()));
        // Moved to before the first row: the table now holds the rows in another order than their times.
        jdbcTemplate.update("UPDATE retrieval_log SET created_at = created_at - interval '1 hour' "
                + "WHERE trigger_message_id = ?", second);

        assertThat(service.listBySession(session)).extracting(RetrievalLogEntry::triggerMessageId)
                .containsExactly(second, first);
    }

    @Test
    void aRowCanOnlyBeOfAKnownKind() {
        UUID session = insertChatSession(insertAgent("Research"), "chat");
        service.record(naive(session, insertUserMessage(session, "q"), "q", List.of()));

        assertThatThrownBy(() -> jdbcTemplate.update("UPDATE retrieval_log SET kind = 'SEARCH' WHERE session_id = ?",
                session)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void aSessionWithoutRowsListsNothing() {
        UUID session = insertChatSession(insertAgent("Research"), "chat");

        assertThat(service.listBySession(session)).isEmpty();
    }

    // Scenario: Deleting a chat
    @Test
    void deletingTheSessionDeletesItsRows() {
        UUID session = insertChatSession(insertAgent("Research"), "chat");
        service.record(naive(session, insertUserMessage(session, "first"), "first", List.of()));
        service.record(naive(session, insertUserMessage(session, "second"), "second", List.of()));

        jdbcTemplate.update("DELETE FROM chat_session WHERE id = ?", session);

        assertThat(countRows("retrieval_log", "session_id = ?", session)).isZero();
    }

    @Test
    void deletingTheTriggerMessageDeletesItsRow() {
        UUID session = insertChatSession(insertAgent("Research"), "chat");
        UUID gone = insertUserMessage(session, "first");
        UUID kept = insertUserMessage(session, "second");
        service.record(naive(session, gone, "first", List.of()));
        service.record(naive(session, kept, "second", List.of()));

        jdbcTemplate.update("DELETE FROM chat_message WHERE id = ?", gone);

        assertThat(service.listBySession(session)).extracting(RetrievalLogEntry::triggerMessageId)
                .containsExactly(kept);
    }

    @Test
    void aSessionThatNoLongerExistsRecordsNothing() {
        UUID session = insertChatSession(insertAgent("Research"), "chat");
        UUID trigger = insertUserMessage(session, "q");
        jdbcTemplate.update("DELETE FROM chat_session WHERE id = ?", session);

        assertThatThrownBy(() -> service.record(naive(session, trigger, "q", List.of())))
                .isInstanceOf(ChatSessionGoneException.class);
        assertThat(countRows("retrieval_log", "session_id = ?", session)).isZero();
    }

}
