package com.thinkxecai.service;

import com.thinkxecai.model.request.SettleVerdictRequest;
import com.thinkxecai.model.vo.EvalScoredCaseVO;
import com.thinkxecai.model.vo.EvalScoringExportVO;
import com.thinkxecai.model.vo.EvalScoringReportVO;
import com.thinkxecai.model.vo.EvalScoringVO;
import com.thinkxecai.model.vo.EvalWaitingItemVO;

import java.util.List;
import java.util.UUID;

/** Scores a completed Agentic run's stored answers in the background (ADR 099). */
public interface EvalScoringFacadeService {

    /**
     * Records a RUNNING scoring of the run and scores it by rule in the background; its answers then wait for judges
     * outside the application. 404 for an unknown run; 409 for a run that is not a completed Agentic run, or while a
     * run, a scoring or an import runs; 400 when the support corpus setting names no corpus of the run's dataset.
     * Nothing is recorded when it is refused.
     */
    EvalScoringVO startScoring(UUID runId);

    /**
     * Asks the running scoring to stop before its next case and returns it as it is now; one that is not running is
     * returned unchanged. 404 for an unknown id.
     */
    EvalScoringVO stopScoring(UUID scoringId);

    /**
     * Scores the cases a FAILED or STOPPED scoring has left. 404 for an unknown id; 409 for a scoring that is running
     * or completed, or while a run, a scoring or an import runs.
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
     * A completed scoring's judged answers with what their judge read, for the cross-check (ADR 101). 404 for an
     * unknown id; 409 until it is completed with nothing waiting.
     */
    EvalScoringExportVO export(UUID scoringId);

    /**
     * What waits for a judge: each answer not yet judged, then each statement judged against word overlap, by case,
     * with what each needs and without an earlier verdict or why it waits. 404 for an unknown id.
     */
    List<EvalWaitingItemVO> listWaiting(UUID scoringId);

    /**
     * Stores a judge's verdict on a waiting item, final, and returns its case as it reads now: the judgement of an
     * answer, or the second verdict on a statement. 404 for an unknown scoring or item; 409 for an answer already
     * judged or a statement already settled; 400 for a verdict that does not fit the item, or a second verdict from
     * the first judge.
     */
    EvalScoredCaseVO settle(UUID scoringId, UUID itemId, SettleVerdictRequest request);

}
