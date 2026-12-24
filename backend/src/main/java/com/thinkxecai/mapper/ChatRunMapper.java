package com.thinkxecai.mapper;

import com.thinkxecai.model.entity.ChatRunEntity;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** SQL lives in resources/mapper/ChatRunMapper.xml (ADR 102). */
public interface ChatRunMapper {

    /** Stores a queued run for a saved user message; fills in the id and queuedAt. */
    int insert(ChatRunEntity entity);

    /** The run of a session's request id, or null. */
    ChatRunEntity selectByRequestId(@Param("sessionId") UUID sessionId, @Param("requestId") UUID requestId);

    /** The run that answers a message, or null. */
    ChatRunEntity selectByMessageId(@Param("messageId") UUID messageId);

    /** Marks the queued run of a message running; 0 when it has no run, or it is no longer queued. */
    int start(@Param("messageId") UUID messageId);

    /**
     * Records a save of the run's messages: its steps when not null, and its ending when not null. Only a run that
     * has not ended or been marked interrupted changes.
     */
    int checkpoint(@Param("messageId") UUID messageId, @Param("steps") Integer steps, @Param("outcome") String outcome);

    /** The database's clock, in the type of the run's times. */
    LocalDateTime now();

    /** Runs still queued or running that were queued before {@code start}, oldest first. */
    List<ChatRunEntity> listUnfinishedQueuedBefore(@Param("start") LocalDateTime start);

    /** Marks a queued or running run interrupted; 0 when it has ended or was already marked. */
    int interrupt(@Param("messageId") UUID messageId);
}
