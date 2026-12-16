package com.thinkxecai.rag.retrieval;

import com.thinkxecai.mapper.DocumentMapper;
import com.thinkxecai.model.entity.ChunkMatchEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.IntFunction;

/** What every {@link Retriever} does the same way: the documents a metadata filter keeps, and the ranked result. */
final class Candidates {

    private Candidates() {
    }

    /**
     * The ids of the documents of {@code kbIds} that meet {@code filter} (ADR 075), or null when the filter is
     * empty, meaning every document. An empty array means no document meets it.
     */
    static UUID[] documentsMeeting(DocumentMapper documentMapper, UUID[] kbIds, MetadataFilter filter) {
        if (filter.isEmpty()) {
            return null;
        }
        return documentMapper.selectIdsByFilter(kbIds, filter.effectiveAt(), filter.apiVersion(),
                        filter.docTypes().toArray(String[]::new), filter.errorCodes().toArray(String[]::new))
                .toArray(UUID[]::new);
    }

    /** The rows in their order, ranked from 1, with no content as "", and each rank's provenance. */
    static List<RetrievedChunk> ranked(List<ChunkMatchEntity> rows, IntFunction<Provenance> provenance) {
        List<RetrievedChunk> ranked = new ArrayList<>(rows.size());
        for (ChunkMatchEntity row : rows) {
            int rank = ranked.size() + 1;
            ranked.add(new RetrievedChunk(row.getId(), row.getDocId(), row.getKbId(), row.getTitle(),
                    row.getHeadingPath() == null ? null : List.of(row.getHeadingPath()),
                    row.getContent() == null ? "" : row.getContent(), row.getDocumentName(), row.getKbName(), rank,
                    provenance.apply(rank),
                    DocumentMetadata.orNull(row.getDocType(), row.getEffectiveFrom(), row.getEffectiveTo(),
                            row.getApiVersions(), row.getErrorCodes())));
        }
        return ranked;
    }
}
