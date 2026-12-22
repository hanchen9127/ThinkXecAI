package com.thinkxecai.controller;

import com.thinkxecai.common.ApiResponse;
import com.thinkxecai.model.vo.EvalScoringVO;
import com.thinkxecai.service.EvalScoringFacadeService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Scorings of completed Agentic runs' answers by a judge model (ADR 099). */
@RestController
@RequestMapping("/api/eval")
@RequiredArgsConstructor
public class EvalScoringController {

    private final EvalScoringFacadeService evalScoringFacadeService;

    /**
     * Starts scoring a completed Agentic run's stored answers in the background with the configured judge. Answers at
     * once with the scoring, RUNNING; the agent is never asked again.
     */
    @PostMapping("/runs/{runId}/scorings")
    public ApiResponse<EvalScoringVO> startEvalScoring(@PathVariable UUID runId) {
        return ApiResponse.success(evalScoringFacadeService.startScoring(runId));
    }

    /** Stops a running scoring before its next case; one that is not running is returned as it is. */
    @PostMapping("/scorings/{scoringId}/stop")
    public ApiResponse<EvalScoringVO> stopEvalScoring(@PathVariable UUID scoringId) {
        return ApiResponse.success(evalScoringFacadeService.stopScoring(scoringId));
    }

    /** Scores the cases a failed or stopped scoring has left, with its own judge and prompts. */
    @PostMapping("/scorings/{scoringId}/resume")
    public ApiResponse<EvalScoringVO> resumeEvalScoring(@PathVariable UUID scoringId) {
        return ApiResponse.success(evalScoringFacadeService.resumeScoring(scoringId));
    }

}
