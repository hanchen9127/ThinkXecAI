package com.thinkxecai.service;

import com.thinkxecai.model.vo.EvalScoringVO;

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

}
