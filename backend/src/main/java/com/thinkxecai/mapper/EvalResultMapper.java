package com.thinkxecai.mapper;

import com.thinkxecai.model.entity.EvalCaseResultEntity;
import com.thinkxecai.model.entity.EvalCaseResultRowEntity;
import com.thinkxecai.model.entity.EvalResultEntity;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

/** SQL lives in resources/mapper/EvalResultMapper.xml. A run's per-case results (V10, ADR 079). */
public interface EvalResultMapper {

    /** Inserts one strategy's result for one case; JSON fields are raw JSON text. */
    int insert(EvalResultEntity entity);

    /**
     * A run's results with their cases' external ids and question types, by strategy and then external id: a fixed
     * order, so a report sums them the same way on every read.
     */
    List<EvalCaseResultEntity> listByRunId(@Param("runId") UUID runId);

    /** A run's results for one strategy with their cases' fields, by case external id. */
    List<EvalCaseResultRowEntity> listCaseResults(@Param("runId") UUID runId, @Param("strategy") String strategy);

}
