package com.thinkxecai.mapper;

import com.thinkxecai.model.entity.EvalCaseEntity;
import com.thinkxecai.model.entity.EvalCaseSummaryEntity;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

/** SQL lives in resources/mapper/EvalCaseMapper.xml. Evaluation cases (V8, ADR 077). */
public interface EvalCaseMapper {

    /**
     * Inserts the case unless its dataset already has one with the same external id; returns 1 when inserted,
     * 0 when it was already there (a resumed import). Fills in the generated id and createdAt when inserted.
     */
    int insertIfAbsent(EvalCaseEntity entity);

    /** A dataset's cases, by external id. */
    List<EvalCaseEntity> listByDatasetId(@Param("datasetId") UUID datasetId);

    /**
     * The cases a run takes, by external id: those of the dataset whose question type, split and difficulty are in
     * the given lists. A null list does not restrict; an empty one is never passed.
     */
    List<EvalCaseEntity> listForRun(@Param("datasetId") UUID datasetId,
                                    @Param("questionTypes") List<String> questionTypes,
                                    @Param("splits") List<String> splits,
                                    @Param("difficulties") List<Integer> difficulties);

    /**
     * The cases of a dataset that match the filters, as the case list shows them, by external id; the filters work as
     * {@link #listForRun}'s.
     */
    List<EvalCaseSummaryEntity> listSummaries(@Param("datasetId") UUID datasetId,
                                              @Param("questionTypes") List<String> questionTypes,
                                              @Param("splits") List<String> splits,
                                              @Param("difficulties") List<Integer> difficulties);

    /** The case, or null. */
    EvalCaseEntity selectById(@Param("id") UUID id);

    /** Stores a case's aligned evidence and its alignment status. */
    int updateAlignment(@Param("id") UUID id, @Param("expectedEvidence") String expectedEvidence,
                        @Param("alignmentStatus") String alignmentStatus);

}
