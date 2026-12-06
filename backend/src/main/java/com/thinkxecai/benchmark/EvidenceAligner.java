package com.thinkxecai.benchmark;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Aligns a case's document evidence, which names the benchmark's own chunks, to ThinkXecAI's chunks (spec
 * benchmark-import, ADR 077): the chunk index gives the evidence's document and section heading, and the evidence
 * aligns to the one chunk of that imported document whose title is that heading. Evidence that does not align keeps
 * its reason, and is never dropped.
 */
public final class EvidenceAligner {

    /** Why a piece of document evidence did not align. */
    public enum Reason {
        NOT_IN_CHUNK_INDEX, DOCUMENT_NOT_IMPORTED, NO_CHUNK_WITH_HEADING, SEVERAL_CHUNKS_WITH_HEADING
    }

    /** The chunks ThinkXecAI holds for the benchmark's documents. */
    public interface Chunks {

        /**
         * The ids of the chunks of document {@code docId} in {@code corpus}'s knowledge base whose title is
         * {@code title}; empty when the document was not imported.
         */
        Optional<List<UUID>> titled(String corpus, String docId, String title);
    }

    /** One piece of document evidence: aligned ({@code chunkId} set) or not ({@code reason} set). */
    public record DocumentEvidence(String evidenceId, String docId, String section, UUID chunkId, Reason reason) {
    }

    /** A case's expected evidence, as stored in {@code eval_case.expected_evidence}. */
    public record ExpectedEvidence(List<DocumentEvidence> documents, List<String> records) {

        /** True when every piece of document evidence aligned, including when there is none. */
        public boolean aligned() {
            return documents.stream().allMatch(evidence -> evidence.chunkId() != null);
        }

        public String alignmentStatus() {
            return aligned() ? "ALIGNED" : "PARTIAL";
        }
    }

    private EvidenceAligner() {
    }

    public static ExpectedEvidence align(BenchmarkCase benchmarkCase, Map<String, IndexChunk> chunkIndex,
                                         Chunks chunks) {
        List<DocumentEvidence> documents = new ArrayList<>();
        for (String evidenceId : benchmarkCase.documentEvidence()) {
            documents.add(alignOne(evidenceId, chunkIndex.get(evidenceId), chunks));
        }
        return new ExpectedEvidence(List.copyOf(documents), benchmarkCase.recordEvidence());
    }

    private static DocumentEvidence alignOne(String evidenceId, IndexChunk indexed, Chunks chunks) {
        if (indexed == null) {
            return new DocumentEvidence(evidenceId, null, null, null, Reason.NOT_IN_CHUNK_INDEX);
        }
        Optional<List<UUID>> titled = chunks.titled(indexed.corpus(), indexed.docId(), indexed.section());
        Reason reason;
        if (titled.isEmpty()) {
            reason = Reason.DOCUMENT_NOT_IMPORTED;
        } else if (titled.get().isEmpty()) {
            reason = Reason.NO_CHUNK_WITH_HEADING;
        } else if (titled.get().size() > 1) {
            reason = Reason.SEVERAL_CHUNKS_WITH_HEADING;
        } else {
            return new DocumentEvidence(evidenceId, indexed.docId(), indexed.section(), titled.get().get(0), null);
        }
        return new DocumentEvidence(evidenceId, indexed.docId(), indexed.section(), null, reason);
    }
}
