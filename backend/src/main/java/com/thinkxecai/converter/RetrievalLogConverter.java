package com.thinkxecai.converter;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.model.RetrievalLogEntry;
import com.thinkxecai.model.entity.RetrievalLogEntity;
import com.thinkxecai.model.vo.DocumentMetadataVO;
import com.thinkxecai.model.vo.MetadataFilterVO;
import com.thinkxecai.model.vo.ProvenanceVO;
import com.thinkxecai.model.vo.RetrievalLogVO;
import com.thinkxecai.model.vo.RetrievedChunkVO;
import com.thinkxecai.rag.retrieval.DocumentMetadata;
import com.thinkxecai.rag.retrieval.MetadataFilter;
import com.thinkxecai.rag.retrieval.Provenance;
import com.thinkxecai.rag.retrieval.RetrievedChunk;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Converts a retrieval log row between its stored shape (RetrievalLogEntity, JSONB columns as text), the typed
 * entry, and the API's view of it.
 */
@Component
@RequiredArgsConstructor
public class RetrievalLogConverter {

    private static final TypeReference<MetadataFilter> FILTER = new TypeReference<>() { };
    private static final TypeReference<List<UUID>> UUIDS = new TypeReference<>() { };
    private static final TypeReference<List<RetrievedChunk>> CHUNKS = new TypeReference<>() { };
    private static final TypeReference<List<String>> STRINGS = new TypeReference<>() { };

    private final ObjectMapper objectMapper;

    public RetrievalLogEntity toEntity(RetrievalLogEntry entry) {
        return RetrievalLogEntity.builder()
                .sessionId(entry.sessionId())
                .triggerMessageId(entry.triggerMessageId())
                .toolMessageId(entry.toolMessageId())
                .kind(entry.kind().name())
                .mode(entry.mode())
                .strategy(entry.strategy())
                .toolName(entry.toolName())
                .query(entry.query())
                .filters(write(entry.filters()))
                .kbIds(write(entry.kbIds()))
                .chunks(write(entry.chunks()))
                .recordIds(entry.recordIds() == null ? null : write(entry.recordIds()))
                .durationMs(entry.durationMs())
                .build();
    }

    public RetrievalLogEntry toEntry(RetrievalLogEntity entity) {
        return new RetrievalLogEntry(entity.getId(), entity.getSessionId(), entity.getTriggerMessageId(),
                entity.getToolMessageId(), RetrievalLogEntry.Kind.valueOf(entity.getKind()), entity.getMode(),
                entity.getStrategy(), entity.getToolName(), entity.getQuery(), read(entity.getFilters(), FILTER),
                read(entity.getKbIds(), UUIDS), read(entity.getChunks(), CHUNKS),
                entity.getRecordIds() == null ? null : read(entity.getRecordIds(), STRINGS),
                entity.getDurationMs(), entity.getCreatedAt());
    }

    public RetrievalLogVO toVO(RetrievalLogEntry entry) {
        return RetrievalLogVO.builder()
                .id(text(entry.id()))
                .sessionId(text(entry.sessionId()))
                .triggerMessageId(text(entry.triggerMessageId()))
                .toolMessageId(text(entry.toolMessageId()))
                .kind(entry.kind())
                .mode(entry.mode())
                .strategy(entry.strategy())
                .toolName(entry.toolName())
                .query(entry.query())
                .filters(toVO(entry.filters()))
                .kbIds(entry.kbIds().stream().map(UUID::toString).toList())
                .chunks(entry.chunks().stream().map(this::toVO).toList())
                .recordIds(entry.recordIds())
                .durationMs(entry.durationMs())
                .createdAt(entry.createdAt())
                .build();
    }

    private MetadataFilterVO toVO(MetadataFilter filter) {
        return MetadataFilterVO.builder()
                .effectiveAt(filter.effectiveAt())
                .apiVersion(filter.apiVersion())
                .docTypes(List.copyOf(filter.docTypes()))
                .errorCodes(List.copyOf(filter.errorCodes()))
                .build();
    }

    private RetrievedChunkVO toVO(RetrievedChunk chunk) {
        Provenance provenance = chunk.provenance();
        return RetrievedChunkVO.builder()
                .chunkId(text(chunk.chunkId()))
                .documentId(text(chunk.documentId()))
                .kbId(text(chunk.kbId()))
                .title(chunk.title())
                .content(chunk.content())
                .documentName(chunk.documentName())
                .kbName(chunk.kbName())
                .rank(chunk.rank())
                // A section a knowledge tool read was not ranked by any stage: no provenance (ADR 095).
                .provenance(provenance == null ? null : ProvenanceVO.builder()
                        .denseRank(provenance.denseRank())
                        .keywordRank(provenance.keywordRank())
                        .fusedScore(provenance.fusedScore())
                        .rerankScore(provenance.rerankScore())
                        .build())
                .metadata(toVO(chunk.metadata()))
                .build();
    }

    private DocumentMetadataVO toVO(DocumentMetadata metadata) {
        return metadata == null ? null : DocumentMetadataVO.builder()
                .docType(metadata.docType())
                .effectiveFrom(metadata.effectiveFrom())
                .effectiveTo(metadata.effectiveTo())
                .apiVersions(metadata.apiVersions())
                .errorCodes(metadata.errorCodes())
                .build();
    }

    private String write(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot write a retrieval log column as JSON", e);
        }
    }

    private <T> T read(String json, TypeReference<T> type) {
        try {
            return objectMapper.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot read a retrieval log column as JSON", e);
        }
    }

    private static String text(UUID id) {
        return Objects.toString(id, null);
    }

}
