package com.thinkxecai.mapper;

import com.thinkxecai.model.entity.EvalAgentCaseEntity;

/** SQL lives in resources/mapper/EvalAgentCaseMapper.xml. How an Agentic run's cases went (V19, ADR 097). */
public interface EvalAgentCaseMapper {

    /** Inserts one case's row; JSON fields are raw JSON text. */
    int insert(EvalAgentCaseEntity entity);

}
