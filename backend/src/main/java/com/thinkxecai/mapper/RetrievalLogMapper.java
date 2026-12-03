package com.thinkxecai.mapper;

import com.thinkxecai.model.entity.RetrievalLogEntity;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

/**
 * SQL lives in resources/mapper/RetrievalLogMapper.xml. Rows are never updated (ADR 074); they are deleted
 * with their session or their trigger message (ON DELETE CASCADE).
 */
public interface RetrievalLogMapper {

    /** Fills in the database-generated id and createdAt. */
    int insert(RetrievalLogEntity entity);

    /** A session's rows, oldest first. */
    List<RetrievalLogEntity> listBySessionId(@Param("sessionId") UUID sessionId);

}
