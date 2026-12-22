package com.thinkxecai.mapper;

import com.thinkxecai.model.entity.EvalAgentCaseEntity;
import com.thinkxecai.model.entity.EvalAnswerScoreEntity;
import com.thinkxecai.model.entity.EvalScoredCaseEntity;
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

    /** Counts one more scored case of a RUNNING scoring; 0 when it is not running. */
    int countCaseDone(@Param("id") UUID id);

    /** Marks a RUNNING scoring COMPLETED; 0 when it is not running. */
    int complete(@Param("id") UUID id);

    /** Marks a RUNNING scoring FAILED with the reason; 0 when it is not running. */
    int fail(@Param("id") UUID id, @Param("reason") String reason);

    /** Marks a RUNNING scoring STOPPED; 0 when it is not running. */
    int stop(@Param("id") UUID id);

    /** Makes a FAILED or STOPPED scoring RUNNING again, its reason cleared; 0 when it is neither. */
    int resume(@Param("id") UUID id);

    /** A run's scorings, latest first. */
    List<EvalScoringEntity> listByRun(@Param("runId") UUID runId);

    /** The session of a run's case; null when the case or its session is gone. */
    UUID selectSessionId(@Param("runId") UUID runId, @Param("caseId") UUID caseId, @Param("repeat") int repeat);

    /** A scoring's cases, by external id. */
    List<EvalScoredCaseEntity> listScoredCases(@Param("scoringId") UUID scoringId);

    EvalScoredCaseEntity selectScoredCase(@Param("scoringId") UUID scoringId, @Param("caseId") UUID caseId,
                                          @Param("repeat") int repeat);

    /** A scoring's verdicts, or one repeat of a case's when {@code caseId} and {@code repeat} are given. */
    List<EvalVerdictEntity> listVerdicts(@Param("scoringId") UUID scoringId, @Param("caseId") UUID caseId,
                                         @Param("repeat") Integer repeat);

    /** The answered cases no judge has judged yet, by external id. */
    List<EvalScoredCaseEntity> listUnjudged(@Param("scoringId") UUID scoringId);

    /** The statements waiting for the second judge, by case external id, then kind and position. */
    List<EvalVerdictEntity> listDisputed(@Param("scoringId") UUID scoringId);

    EvalVerdictEntity selectVerdict(@Param("scoringId") UUID scoringId, @Param("id") UUID id);

    /** Stores a judgement of an answered case, once: 0 when it is judged already. Counts and claims are raw JSON. */
    int judge(@Param("scoringId") UUID scoringId, @Param("caseId") UUID caseId, @Param("repeat") int repeat,
              @Param("judgedBy") String judgedBy,
              @Param("claims") String claims, @Param("faithfulness") String faithfulness,
              @Param("relevancy") String relevancy);

    /** Stores the judge's verdict on a statement, and settles it unless {@code settled} is false. */
    int judgeStatement(@Param("id") UUID id, @Param("holds") boolean holds, @Param("reason") String reason,
                       @Param("settled") boolean settled, @Param("judge") String judge);

    /** Stores the second judge's verdict on a statement that waits; 0 once it is settled. */
    int settle(@Param("id") UUID id, @Param("holds") boolean holds, @Param("reason") String reason,
               @Param("judge") String judge);

}
