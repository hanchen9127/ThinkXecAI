package com.thinkxecai.mapper;

import com.thinkxecai.model.entity.EvalRunEntity;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

/**
 * SQL lives in resources/mapper/EvalRunMapper.xml. A run is inserted RUNNING (the partial unique index
 * eval_run_one_running refuses a second) and finished once, as COMPLETED, FAILED or STOPPED (ADR 079).
 */
public interface EvalRunMapper {

    /**
     * Inserts a RUNNING run with its dataset, release, kind, agent (AGENT only), repeats, strategies and their
     * settings, k values, filters and case count; fills in the generated id and startedAt. JSON fields are raw JSON
     * text.
     */
    int insertRunning(EvalRunEntity entity);

    EvalRunEntity selectById(@Param("id") UUID id);

    /** Runs recorded as RUNNING: at most one. */
    List<EvalRunEntity> listRunning();

    /** The runs of one dataset, or every run when {@code datasetId} is null, the latest started first. */
    List<EvalRunEntity> list(@Param("datasetId") UUID datasetId);

    /** Stores the embedding identity and the knowledge bases' chunk counts a RUNNING run searches with. */
    int recordInputs(@Param("id") UUID id, @Param("embeddingIdentity") String embeddingIdentity,
                     @Param("kbChunkCounts") String kbChunkCounts);

    /** Counts one more finished case of a RUNNING run; 0 when it is not running. */
    int countCaseDone(@Param("id") UUID id);

    /** Marks a RUNNING run COMPLETED; 0 when it is not running. */
    int complete(@Param("id") UUID id);

    /** Marks a RUNNING run FAILED with the reason; 0 when it is not running. */
    int fail(@Param("id") UUID id, @Param("reason") String reason);

    /** Marks a RUNNING run STOPPED; 0 when it is not running. */
    int stop(@Param("id") UUID id);

}
