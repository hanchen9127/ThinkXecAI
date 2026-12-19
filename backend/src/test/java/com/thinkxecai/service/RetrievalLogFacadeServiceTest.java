package com.thinkxecai.service;

import com.thinkxecai.exception.BizException;
import com.thinkxecai.model.RetrievalLogEntry;
import com.thinkxecai.model.vo.DocumentMetadataVO;
import com.thinkxecai.model.vo.RetrievalLogVO;
import com.thinkxecai.rag.retrieval.DocumentMetadata;
import com.thinkxecai.rag.retrieval.MetadataFilter;
import com.thinkxecai.rag.retrieval.Provenance;
import com.thinkxecai.rag.retrieval.RetrievedChunk;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Listing a session's retrieval log through the API's service (spec retrieval-log), against the database. */
class RetrievalLogFacadeServiceTest extends ServiceTestSupport {

    @Autowired
    private RetrievalLogFacadeService service;

    @Autowired
    private RetrievalLogService retrievalLog;

    private UUID userSays(UUID session, String text) {
        return jdbcTemplate.queryForObject("INSERT INTO chat_message (session_id, role, content) VALUES (?, 'user', ?) "
                + "RETURNING id", UUID.class, session, text);
    }

    // Scenario: Two questions in a chat
    @Test
    void twoQuestionsAreListedOldestFirstEachNamingItsQuestion() {
        UUID session = insertChatSession(insertAgent("Helper"), "chat");
        UUID kb = UUID.randomUUID();
        UUID first = userSays(session, "First question");
        RetrievedChunk section = new RetrievedChunk(UUID.randomUUID(), UUID.randomUUID(), kb, "Return window",
                List.of(), "Returns are accepted for 30 days.", "returns.md", "Store policies", 1, Provenance.dense(1),
                new DocumentMetadata("policy", LocalDate.of(2026, 3, 1), LocalDate.of(2026, 9, 1), List.of("v1", "v2"),
                        List.of("E42")));
        RetrievedChunk plain = new RetrievedChunk(UUID.randomUUID(), UUID.randomUUID(), kb, "Exchanges", List.of(),
                "Exchanges are free.", "exchanges.md", "Store policies", 1, Provenance.dense(1), null);
        retrievalLog.record(RetrievalLogEntry.retrieval(session, first, "NAIVE", "naive", "First question",
                MetadataFilter.NONE, List.of(kb), List.of(section), 84));
        UUID second = userSays(session, "Second question");
        retrievalLog.record(RetrievalLogEntry.retrieval(session, second, "NAIVE", "naive", "Second question",
                MetadataFilter.NONE, List.of(kb), List.of(plain), 12));

        List<RetrievalLogVO> rows = service.listRetrievalLogBySession(session);

        assertThat(rows).extracting(RetrievalLogVO::getTriggerMessageId)
                .containsExactly(first.toString(), second.toString());
        RetrievalLogVO row = rows.get(0);
        assertThat(row.getId()).isNotNull();
        assertThat(row.getSessionId()).isEqualTo(session.toString());
        assertThat(row.getKind()).isEqualTo(RetrievalLogEntry.Kind.RETRIEVAL);
        assertThat(row.getKbIds()).containsExactly(kb.toString());
        assertThat(row.getFilters().getDocTypes()).isEmpty();
        assertThat(row.getDurationMs()).isEqualTo(84);
        assertThat(row.getCreatedAt()).isNotNull();
        assertThat(row.getChunks()).singleElement().satisfies(chunk -> {
            assertThat(chunk.getChunkId()).isEqualTo(section.chunkId().toString());
            assertThat(chunk.getDocumentId()).isEqualTo(section.documentId().toString());
            assertThat(chunk.getKbId()).isEqualTo(kb.toString());
            assertThat(chunk.getTitle()).isEqualTo("Return window");
            assertThat(chunk.getContent()).isEqualTo("Returns are accepted for 30 days.");
            assertThat(chunk.getDocumentName()).isEqualTo("returns.md");
            assertThat(chunk.getKbName()).isEqualTo("Store policies");
            assertThat(chunk.getRank()).isEqualTo(1);
            assertThat(chunk.getProvenance().getDenseRank()).isEqualTo(1);
            assertThat(chunk.getProvenance().getKeywordRank()).isNull();
            assertThat(chunk.getMetadata()).isEqualTo(new DocumentMetadataVO("policy", LocalDate.of(2026, 3, 1),
                    LocalDate.of(2026, 9, 1), List.of("v1", "v2"), List.of("E42")));
        });
        assertThat(rows.get(1).getChunks()).singleElement()
                .satisfies(chunk -> assertThat(chunk.getMetadata()).isNull());
    }

    // A section a knowledge tool read was ranked by no stage, so it has no provenance (ADR 095)
    @Test
    void aReadSectionIsListedWithoutProvenance() {
        UUID session = insertChatSession(insertAgent("Investigator"), "chat");
        UUID kb = UUID.randomUUID();
        UUID question = userSays(session, "Why was the retry late?");
        UUID toolMessage = jdbcTemplate.queryForObject("INSERT INTO chat_message (session_id, role, content) "
                + "VALUES (?, 'tool', '{}') RETURNING id", UUID.class, session);
        RetrievedChunk read = new RetrievedChunk(UUID.randomUUID(), UUID.randomUUID(), kb, "Step 6", List.of(),
                "Wait, then retry.", "retries.md", "Docs", 1, null, null);
        retrievalLog.record(RetrievalLogEntry.knowledgeTool(session, question, toolMessage, "AGENTIC",
                "readNeighbours", null, "{}", MetadataFilter.NONE, List.of(kb), List.of(read), 3));

        assertThat(service.listRetrievalLogBySession(session)).singleElement().satisfies(row -> {
            assertThat(row.getKind()).isEqualTo(RetrievalLogEntry.Kind.KNOWLEDGE_TOOL);
            assertThat(row.getChunks()).singleElement().satisfies(chunk -> {
                assertThat(chunk.getTitle()).isEqualTo("Step 6");
                assertThat(chunk.getProvenance()).isNull();
            });
        });
    }

    @Test
    void aSessionWithoutRowsListsNothing() {
        assertThat(service.listRetrievalLogBySession(insertChatSession(insertAgent("Helper"), "chat"))).isEmpty();
    }

    // Scenario: An unknown session
    @Test
    void anUnknownSessionIs404() {
        assertThatThrownBy(() -> service.listRetrievalLogBySession(UUID.randomUUID()))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(404));
    }

}
