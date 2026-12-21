package com.thinkxecai.mapper;

import com.thinkxecai.model.entity.EvalAgentCaseEntity;
import com.thinkxecai.model.entity.EvalAgentCaseRowEntity;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

/** SQL lives in resources/mapper/EvalAgentCaseMapper.xml. How an Agentic run's cases went (V19, ADR 097). */
public interface EvalAgentCaseMapper {

    /** Inserts one case's row; JSON fields are raw JSON text. */
    int insert(EvalAgentCaseEntity entity);

    /** A run's cases, failed ones too, with their cases' fields, by case external id. */
    List<EvalAgentCaseRowEntity> listByRunId(@Param("runId") UUID runId);

}
