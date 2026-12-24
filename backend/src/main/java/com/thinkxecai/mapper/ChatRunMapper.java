package com.thinkxecai.mapper;

import com.thinkxecai.model.entity.ChatRunEntity;
import org.apache.ibatis.annotations.Param;

import java.util.UUID;

/** SQL lives in resources/mapper/ChatRunMapper.xml (ADR 102). */
public interface ChatRunMapper {

    /** Stores a queued run for a saved user message; fills in the id and queuedAt. */
    int insert(ChatRunEntity entity);

    /** The run of a session's request id, or null. */
    ChatRunEntity selectByRequestId(@Param("sessionId") UUID sessionId, @Param("requestId") UUID requestId);

    /** The run that answers a message, or null. */
    ChatRunEntity selectByMessageId(@Param("messageId") UUID messageId);
}
