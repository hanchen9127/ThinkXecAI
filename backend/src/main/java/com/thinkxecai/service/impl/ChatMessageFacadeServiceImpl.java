package com.thinkxecai.service.impl;

import com.thinkxecai.converter.ChatMessageConverter;
import com.thinkxecai.event.ChatEvent;
import com.thinkxecai.exception.BizException;
import com.thinkxecai.mapper.ChatMessageMapper;
import com.thinkxecai.mapper.ChatRunMapper;
import com.thinkxecai.mapper.ChatSessionMapper;
import com.thinkxecai.model.dto.ChatMessageDTO;
import com.thinkxecai.model.entity.ChatMessageEntity;
import com.thinkxecai.model.entity.ChatRunEntity;
import com.thinkxecai.model.entity.ChatSessionEntity;
import com.thinkxecai.model.request.CreateChatMessageRequest;
import com.thinkxecai.model.vo.ChatMessageVO;
import com.thinkxecai.service.ChatMessageFacadeService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ChatMessageFacadeServiceImpl implements ChatMessageFacadeService {

    private final ChatMessageMapper chatMessageMapper;
    private final ChatRunMapper chatRunMapper;
    private final ChatSessionMapper chatSessionMapper;
    private final ChatMessageConverter chatMessageConverter;
    private final ApplicationEventPublisher eventPublisher;

    @Override
    public List<ChatMessageVO> listChatMessagesBySession(UUID sessionId, Long after) {
        if (after != null && after < 0) {
            throw new BizException(400, "after: must be 0 or more");
        }
        findSession(sessionId);
        return chatMessageMapper.listBySessionIdAfter(sessionId, after == null ? 0 : after).stream()
                .map(this::toVO)
                .toList();
    }

    @Override
    @Transactional
    public ChatMessageVO createChatMessage(CreateChatMessageRequest request) {
        // Locked like the touch below: the session cannot be deleted or lose its agent before the message
        // is saved, and two messages to one session take turns (ADR 037).
        ChatSessionEntity session = chatSessionMapper.selectByIdForNoKeyUpdate(request.getSessionId());
        if (session == null) {
            throw new BizException(404, "Chat session not found");
        }
        EvaluationSessions.requireChat(session);
        if (session.getAgentId() == null) {
            throw new BizException(409, "Chat session has no agent");
        }

        ChatMessageDTO dto = chatMessageConverter.fromCreateRequest(request);
        // The session's row lock above serializes the posts to one session, so a request id sent twice at once is
        // read here by the second post; the unique constraint is only a backstop (ADR 102).
        ChatRunEntity sent = chatRunMapper.selectByRequestId(session.getId(), request.getRequestId());
        if (sent != null) {
            ChatMessageEntity saved = findExisting(sent.getMessageId());
            if (!Objects.equals(saved.getContent(), dto.getContent())) {
                throw new BizException(409, "This request id was already used for another message.");
            }
            return toVO(saved);
        }
        ChatMessageEntity entity = chatMessageConverter.toEntity(dto);
        chatMessageMapper.insert(entity);
        chatRunMapper.insert(ChatRunEntity.builder()
                .sessionId(session.getId()).messageId(entity.getId()).requestId(request.getRequestId()).build());
        chatSessionMapper.touch(session.getId());
        eventPublisher.publishEvent(new ChatEvent(session.getAgentId(), session.getId(), entity.getId()));
        return toVO(findExisting(entity.getId()));
    }

    @Override
    @Transactional
    public void deleteChatMessage(UUID chatMessageId) {
        EvaluationSessions.requireChat(findSession(findExisting(chatMessageId).getSessionId()));
        if (chatMessageMapper.deleteById(chatMessageId) == 0) {
            throw notFound();
        }
    }

    private ChatSessionEntity findSession(UUID sessionId) {
        ChatSessionEntity session = chatSessionMapper.selectById(sessionId);
        if (session == null) {
            throw new BizException(404, "Chat session not found");
        }
        return session;
    }

    private ChatMessageEntity findExisting(UUID chatMessageId) {
        ChatMessageEntity entity = chatMessageMapper.selectById(chatMessageId);
        if (entity == null) {
            throw notFound();
        }
        return entity;
    }

    private ChatMessageVO toVO(ChatMessageEntity entity) {
        return chatMessageConverter.toVO(chatMessageConverter.toDTO(entity));
    }

    private static BizException notFound() {
        return new BizException(404, "Chat message not found");
    }

}
