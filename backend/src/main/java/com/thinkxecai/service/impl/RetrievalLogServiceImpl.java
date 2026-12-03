package com.thinkxecai.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.exception.ChatSessionGoneException;
import com.thinkxecai.mapper.ChatSessionMapper;
import com.thinkxecai.mapper.RetrievalLogMapper;
import com.thinkxecai.model.RetrievalLogEntry;
import com.thinkxecai.model.entity.RetrievalLogEntity;
import com.thinkxecai.rag.retrieval.MetadataFilter;
import com.thinkxecai.rag.retrieval.RetrievedChunk;
import com.thinkxecai.service.RetrievalLogService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class RetrievalLogServiceImpl implements RetrievalLogService {

    private static final TypeReference<List<UUID>> UUIDS = new TypeReference<>() { };
    private static final TypeReference<List<RetrievedChunk>> CHUNKS = new TypeReference<>() { };
    private static final TypeReference<List<String>> STRINGS = new TypeReference<>() { };

    private final RetrievalLogMapper retrievalLogMapper;
    private final ChatSessionMapper chatSessionMapper;
    private final ObjectMapper objectMapper;

    @Override
    @Transactional
    public RetrievalLogEntry record(RetrievalLogEntry entry) {
        // The lock a new message takes (ADR 037): the session cannot be deleted while its row is written.
        // The session's updated_at is left alone: a row is not a message.
        if (chatSessionMapper.selectByIdForNoKeyUpdate(entry.sessionId()) == null) {
            throw new ChatSessionGoneException(entry.sessionId());
        }
        RetrievalLogEntity entity = toEntity(entry);
        retrievalLogMapper.insert(entity);
        return toEntry(entity);
    }

    @Override
    @Transactional(readOnly = true)
    public List<RetrievalLogEntry> listBySession(UUID sessionId) {
        return retrievalLogMapper.listBySessionId(sessionId).stream().map(this::toEntry).toList();
    }

    private RetrievalLogEntity toEntity(RetrievalLogEntry entry) {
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

    private RetrievalLogEntry toEntry(RetrievalLogEntity entity) {
        return new RetrievalLogEntry(entity.getId(), entity.getSessionId(), entity.getTriggerMessageId(),
                entity.getToolMessageId(), RetrievalLogEntry.Kind.valueOf(entity.getKind()), entity.getMode(),
                entity.getStrategy(), entity.getToolName(), entity.getQuery(),
                read(entity.getFilters(), MetadataFilter.class), read(entity.getKbIds(), UUIDS),
                read(entity.getChunks(), CHUNKS),
                entity.getRecordIds() == null ? null : read(entity.getRecordIds(), STRINGS),
                entity.getDurationMs(), entity.getCreatedAt());
    }

    private String write(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot write a retrieval log column as JSON", e);
        }
    }

    private <T> T read(String json, Class<T> type) {
        try {
            return objectMapper.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot read a retrieval log column as JSON", e);
        }
    }

    private <T> T read(String json, TypeReference<T> type) {
        try {
            return objectMapper.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot read a retrieval log column as JSON", e);
        }
    }

}
