package com.thinkxecai.rag.retrieval;

import com.thinkxecai.mapper.ChunkMapper;
import com.thinkxecai.mapper.DocumentMapper;
import com.thinkxecai.model.entity.DocumentEntity;
import com.thinkxecai.model.entity.DocumentSummaryEntity;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Reads sections and documents of given knowledge bases in document order, for the knowledge tools: what a search
 * found, read around or in full. A section or document outside the knowledge bases given reads as not there. Sections
 * come as {@link RetrievedChunk}s ranked by their place in the result, from 1, with no provenance: no stage ranked
 * them.
 */
@Component
public class SectionReader {

    private final ChunkMapper chunkMapper;
    private final DocumentMapper documentMapper;

    public SectionReader(ChunkMapper chunkMapper, DocumentMapper documentMapper) {
        this.chunkMapper = chunkMapper;
        this.documentMapper = documentMapper;
    }

    /** The section and up to {@code before} and {@code after} around it; empty when it is not in {@code kbIds}. */
    public List<RetrievedChunk> neighbours(List<UUID> kbIds, UUID sectionId, int before, int after) {
        return Candidates.ranked(chunkMapper.selectNeighbours(array(kbIds), sectionId, before, after), rank -> null);
    }

    /** The document's first {@code limit} sections; empty when it is not in {@code kbIds} or has no sections. */
    public List<RetrievedChunk> document(List<UUID> kbIds, UUID documentId, int limit) {
        return Candidates.ranked(chunkMapper.selectDocumentSections(array(kbIds), documentId, limit), rank -> null);
    }

    /** At most {@code limit} documents of {@code kbIds} that meet {@code filter}, by name then id. */
    public List<DocumentSummaryEntity> documents(List<UUID> kbIds, MetadataFilter filter, int limit) {
        UUID[] scope = array(kbIds);
        UUID[] meeting = Candidates.documentsMeeting(documentMapper, scope, filter);
        if (meeting != null && meeting.length == 0) {
            return List.of();
        }
        return documentMapper.listSummaries(scope, meeting, limit);
    }

    /** The stored document, or null when there is none in {@code kbIds}. */
    public DocumentEntity documentIn(List<UUID> kbIds, UUID documentId) {
        DocumentEntity document = documentMapper.selectById(documentId);
        return document == null || !kbIds.contains(document.getKbId()) ? null : document;
    }

    private static UUID[] array(List<UUID> kbIds) {
        return kbIds.toArray(UUID[]::new);
    }

}
