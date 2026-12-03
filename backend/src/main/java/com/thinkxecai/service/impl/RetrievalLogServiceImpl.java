package com.thinkxecai.service.impl;

import com.thinkxecai.converter.RetrievalLogConverter;
import com.thinkxecai.exception.ChatSessionGoneException;
import com.thinkxecai.mapper.ChatSessionMapper;
import com.thinkxecai.mapper.RetrievalLogMapper;
import com.thinkxecai.model.RetrievalLogEntry;
import com.thinkxecai.model.entity.RetrievalLogEntity;
import com.thinkxecai.service.RetrievalLogService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class RetrievalLogServiceImpl implements RetrievalLogService {

    private final RetrievalLogMapper retrievalLogMapper;
    private final ChatSessionMapper chatSessionMapper;
    private final RetrievalLogConverter retrievalLogConverter;

    @Override
    @Transactional
    public RetrievalLogEntry record(RetrievalLogEntry entry) {
        // The lock a new message takes (ADR 037): the session cannot be deleted while its row is written.
        // The session's updated_at is left alone: a row is not a message.
        if (chatSessionMapper.selectByIdForNoKeyUpdate(entry.sessionId()) == null) {
            throw new ChatSessionGoneException(entry.sessionId());
        }
        RetrievalLogEntity entity = retrievalLogConverter.toEntity(entry);
        retrievalLogMapper.insert(entity);
        return retrievalLogConverter.toEntry(entity);
    }

    @Override
    @Transactional(readOnly = true)
    public List<RetrievalLogEntry> listBySession(UUID sessionId) {
        return retrievalLogMapper.listBySessionId(sessionId).stream().map(retrievalLogConverter::toEntry).toList();
    }

}
