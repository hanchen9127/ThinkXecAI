package com.thinkxecai.service;

import com.thinkxecai.model.request.SettleVerdictRequest;
import com.thinkxecai.model.vo.EvalScoredCaseVO;
import com.thinkxecai.model.vo.EvalScoringReportVO;
import com.thinkxecai.model.vo.EvalScoringVO;
import com.thinkxecai.model.vo.EvalWaitingItemVO;

import java.util.List;
import java.util.UUID;

/** Scores a completed Agentic run's stored answers in the background (ADR 099). */
public interface EvalScoringFacadeService {

    /**
     * Records a RUNNING scoring of the run with the configured judge and scores it in the background. 404 for an
     * unknown run; 409 for a run that is not a completed Agentic run, one whose agent used the judge's model, or while
     * a run, a scoring or an import runs; 400 when the support corpus setting names no corpus of the run's dataset.
     * Nothing is recorded when it is refused.
     */
    EvalScoringVO startScoring(UUID runId);

    /**
     * Asks the running scoring to stop before its next case and returns it as it is now; one that is not running is
     * returned unchanged. 404 for an unknown id.
     */
    EvalScoringVO stopScoring(UUID scoringId);

    /**
     * Scores the cases a FAILED or STOPPED scoring has left, with its own judge and prompts' version. 404 for an
     * unknown id; 409 for a scoring that is running or completed, when the configured judge or the prompts' version is
     * no longer its own, or while a run, a scoring or an import runs.
     */
    EvalScoringVO resumeScoring(UUID scoringId);

    /** A run's scorings, latest first. 404 for an unknown run. */
    List<EvalScoringVO> listScorings(UUID runId);

    /** One scoring. 404 for an unknown id. */
    EvalScoringVO getScoring(UUID scoringId);

    /**
     * A completed scoring's figures, over all cases and by question type, read from its verdicts as settled so far.
     * 404 for an unknown id; 409 until it is completed.
     */
    EvalScoringReportVO getReport(UUID scoringId);

    /** A completed scoring's cases, by external id. 404 for an unknown id; 409 until it is completed. */
    List<EvalScoredCaseVO> listResults(UUID scoringId);

    /**
     * What waits for the second judge, by case: what each item needs, without an earlier verdict or why it waits. 404
     * for an unknown id.
     */
    List<EvalWaitingItemVO> listWaiting(UUID scoringId);

    /**
     * Stores the second judge's verdict on a waiting item, final, and returns its case as it reads now. 404 for an
     * unknown scoring or item; 409 for an item already settled; 400 for a verdict that does not fit the item.
     */
    EvalScoredCaseVO settle(UUID scoringId, UUID itemId, SettleVerdictRequest request);

}
