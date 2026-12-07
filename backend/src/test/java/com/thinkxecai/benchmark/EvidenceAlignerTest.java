package com.thinkxecai.benchmark;

import com.thinkxecai.benchmark.EvidenceAligner.DocumentEvidence;
import com.thinkxecai.benchmark.EvidenceAligner.ExpectedEvidence;
import com.thinkxecai.benchmark.EvidenceAligner.Reason;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Alignment against hand-built chunks: a document's chunk titles stand in for what an upload stored. */
class EvidenceAlignerTest {

    private static final UUID WHAT_HAPPENS_NEXT = UUID.randomUUID();
    private static final UUID HOW_TO_REPORT = UUID.randomUUID();

    private final Map<String, IndexChunk> index = Map.of(
            "doc:D-1#c002", new IndexChunk("doc:D-1#c002", "D-1", "data/knowledge/guides/D-1.md", "guides", "How to report", "search_guides"),
            "doc:D-1#c003", new IndexChunk("doc:D-1#c003", "D-1", "data/knowledge/guides/D-1.md", "guides", "What happens next", "search_guides"),
            "doc:D-1#c004", new IndexChunk("doc:D-1#c004", "D-1", "data/knowledge/guides/D-1.md", "guides", "Damage photos", "search_guides"),
            "doc:D-2#c001", new IndexChunk("doc:D-2#c001", "D-2", "data/knowledge/guides/D-2.md", "guides", "Intro", "search_guides"),
            "doc:D-3#c002", new IndexChunk("doc:D-3#c002", "D-3", "data/knowledge/guides/D-3.md", "guides", "Notes", "search_guides"));

    /** D-1 is imported with three titled chunks, D-3 with two chunks titled "Notes"; D-2 is not imported. */
    private final Map<String, Map<String, List<UUID>>> stored = new HashMap<>(Map.of(
            "guides/D-1", Map.of("Reporting damage", List.of(UUID.randomUUID()),
                    "How to report", List.of(HOW_TO_REPORT), "What happens next", List.of(WHAT_HAPPENS_NEXT)),
            "guides/D-3", Map.of("Notes", List.of(UUID.randomUUID(), UUID.randomUUID()))));

    private final EvidenceAligner.Chunks chunks = (corpus, docId, title) ->
            Optional.ofNullable(stored.get(corpus + "/" + docId)).map(titles -> titles.getOrDefault(title, List.of()));

    @Test
    void evidenceAlignsToTheChunkWithItsSectionsHeading() {
        ExpectedEvidence aligned = align("doc:D-1#c003", "doc:D-1#c002");

        assertThat(aligned.documents()).containsExactly(
                new DocumentEvidence("doc:D-1#c003", "D-1", "What happens next", WHAT_HAPPENS_NEXT, null),
                new DocumentEvidence("doc:D-1#c002", "D-1", "How to report", HOW_TO_REPORT, null));
        assertThat(aligned.alignmentStatus()).isEqualTo("ALIGNED");
    }

    @Test
    void evidenceWhoseSectionIsNoChunksHeadingStaysUnaligned() {
        assertThat(align("doc:D-1#c004").documents()).containsExactly(
                new DocumentEvidence("doc:D-1#c004", "D-1", "Damage photos", null, Reason.NO_CHUNK_WITH_HEADING));
    }

    @Test
    void evidenceMissingFromTheChunkIndexStaysUnaligned() {
        assertThat(align("doc:D-1#c009").documents()).containsExactly(
                new DocumentEvidence("doc:D-1#c009", null, null, null, Reason.NOT_IN_CHUNK_INDEX));
    }

    @Test
    void evidenceOfADocumentNotImportedStaysUnaligned() {
        assertThat(align("doc:D-2#c001").documents()).containsExactly(
                new DocumentEvidence("doc:D-2#c001", "D-2", "Intro", null, Reason.DOCUMENT_NOT_IMPORTED));
    }

    @Test
    void evidenceWhoseHeadingSeveralChunksHaveStaysUnaligned() {
        assertThat(align("doc:D-3#c002").documents()).containsExactly(
                new DocumentEvidence("doc:D-3#c002", "D-3", "Notes", null, Reason.SEVERAL_CHUNKS_WITH_HEADING));
    }

    @Test
    void aCaseWithOneUnalignedPieceIsPartialAndKeepsBoth() {
        ExpectedEvidence partial = align("doc:D-1#c003", "doc:D-1#c004");

        assertThat(partial.alignmentStatus()).isEqualTo("PARTIAL");
        assertThat(partial.documents()).extracting(DocumentEvidence::evidenceId)
                .containsExactly("doc:D-1#c003", "doc:D-1#c004");
    }

    @Test
    void aCaseWithNoDocumentEvidenceIsAlignedAndKeepsItsRecords() {
        ExpectedEvidence onlyRecords = EvidenceAligner.align(
                benchmarkCase(List.of(), List.of("sql:account:a1", "negative:rule:x")), index, chunks);

        assertThat(onlyRecords.alignmentStatus()).isEqualTo("ALIGNED");
        assertThat(onlyRecords.documents()).isEmpty();
        assertThat(onlyRecords.records()).containsExactly("sql:account:a1", "negative:rule:x");
    }

    @Test
    void theChunkIsLookedUpInTheCorpusTheIndexNames() {
        stored.put("tickets/D-1", Map.of("What happens next", List.of(UUID.randomUUID())));

        assertThat(align("doc:D-1#c003").documents().get(0).chunkId()).isEqualTo(WHAT_HAPPENS_NEXT);
    }

    private ExpectedEvidence align(String... documentEvidence) {
        return EvidenceAligner.align(benchmarkCase(List.of(documentEvidence), List.of()), index, chunks);
    }

    private static BenchmarkCase benchmarkCase(List<String> documents, List<String> records) {
        return new BenchmarkCase("Q-1", "q", "SIMPLE_RETRIEVAL", 1, "DEV", null, null, null, "[]", "[]", "[]", "[]",
                "[]", null, documents, records, "{}");
    }
}
