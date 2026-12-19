package com.thinkxecai.mapper;

import com.thinkxecai.model.entity.ConditionExtractionEntity;
import com.thinkxecai.model.entity.SessionConditionEntity;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

/**
 * SQL lives in resources/mapper/CaseConditionMapper.xml. Rows are never updated (ADR 096 §4); they are deleted with
 * their session or the message they read (ON DELETE CASCADE).
 */
public interface CaseConditionMapper {

    /** Fills in the database-generated id and createdAt. */
    int insertExtraction(ConditionExtractionEntity entity);

    /** Fills in the database-generated id. */
    int insertCondition(SessionConditionEntity entity);

    ConditionExtractionEntity selectExtractionByMessageId(@Param("messageId") UUID messageId);

    /** A session's extractions, oldest first. */
    List<ConditionExtractionEntity> listExtractionsBySession(@Param("sessionId") UUID sessionId);

    /** A session's rows, in the order they replay: by extraction, oldest first, then position. */
    List<SessionConditionEntity> listConditionsBySession(@Param("sessionId") UUID sessionId);

}
