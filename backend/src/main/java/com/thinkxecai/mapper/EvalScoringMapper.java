package com.thinkxecai.mapper;

import com.thinkxecai.model.entity.EvalAgentCaseEntity;
import com.thinkxecai.model.entity.EvalAnswerScoreEntity;
import com.thinkxecai.model.entity.EvalScoringEntity;
import com.thinkxecai.model.entity.EvalVerdictEntity;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

/**
 * SQL lives in resources/mapper/EvalScoringMapper.xml. Scorings of Agentic runs (V20, ADR 099). A scoring is inserted
 * RUNNING (the partial unique index eval_scoring_one_running refuses a second) and ends COMPLETED, FAILED or STOPPED;
 * a FAILED or STOPPED one may run again.
 */
public interface EvalScoringMapper {

    /** Inserts a RUNNING scoring; fills in the generated id and startedAt. {@code supportKbs} is raw JSON text. */
    int insertRunning(EvalScoringEntity entity);

    EvalScoringEntity selectById(@Param("id") UUID id);

    /** Scorings recorded as RUNNING: at most one. */
    List<EvalScoringEntity> listRunning();

    /** How many of a run's cases a scoring takes: every one that did not fail. */
    int countCasesToScore(@Param("runId") UUID runId);

    /** The run's cases that did not fail and that the scoring has not scored yet, by case external id. */
    List<EvalAgentCaseEntity> listCasesToScore(@Param("scoringId") UUID scoringId, @Param("runId") UUID runId);

    int insertAnswerScore(EvalAnswerScoreEntity entity);

    int insertVerdict(EvalVerdictEntity entity);

    /**
     * Counts one more scored case of a RUNNING scoring with the judge calls and tokens it took; tokens null when none
     * was reported. 0 when it is not running.
     */
    int countCaseDone(@Param("id") UUID id, @Param("calls") int calls, @Param("tokens") Long tokens);

    /** Marks a RUNNING scoring COMPLETED; 0 when it is not running. */
    int complete(@Param("id") UUID id);

    /** Marks a RUNNING scoring FAILED with the reason; 0 when it is not running. */
    int fail(@Param("id") UUID id, @Param("reason") String reason);

    /** Marks a RUNNING scoring STOPPED; 0 when it is not running. */
    int stop(@Param("id") UUID id);

    /** Makes a FAILED or STOPPED scoring RUNNING again, its reason cleared; 0 when it is neither. */
    int resume(@Param("id") UUID id);

}
