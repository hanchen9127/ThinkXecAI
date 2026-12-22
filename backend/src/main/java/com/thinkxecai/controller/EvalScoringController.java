package com.thinkxecai.controller;

import com.thinkxecai.common.ApiResponse;
import com.thinkxecai.model.request.SettleVerdictRequest;
import com.thinkxecai.model.vo.EvalScoredCaseVO;
import com.thinkxecai.model.vo.EvalScoringReportVO;
import com.thinkxecai.model.vo.EvalScoringVO;
import com.thinkxecai.model.vo.EvalWaitingItemVO;
import com.thinkxecai.service.EvalScoringFacadeService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Scorings of completed Agentic runs' answers, by rule and by judges outside the application (ADR 099). */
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

    /** A run's scorings, latest first. */
    @GetMapping("/runs/{runId}/scorings")
    public ApiResponse<List<EvalScoringVO>> listEvalScorings(@PathVariable UUID runId) {
        return ApiResponse.success(evalScoringFacadeService.listScorings(runId));
    }

    /** One scoring, with its judge, prompts' version, status, counts and judge tokens. */
    @GetMapping("/scorings/{scoringId}")
    public ApiResponse<EvalScoringVO> getEvalScoring(@PathVariable UUID scoringId) {
        return ApiResponse.success(evalScoringFacadeService.getScoring(scoringId));
    }

    /** A completed scoring's figures, over all cases and by question type; 409 until it is completed. */
    @GetMapping("/scorings/{scoringId}/report")
    public ApiResponse<EvalScoringReportVO> getEvalScoringReport(@PathVariable UUID scoringId) {
        return ApiResponse.success(evalScoringFacadeService.getReport(scoringId));
    }

    /** A completed scoring's cases, with their verdicts and scores; 409 until it is completed. */
    @GetMapping("/scorings/{scoringId}/results")
    public ApiResponse<List<EvalScoredCaseVO>> listEvalScoringResults(@PathVariable UUID scoringId) {
        return ApiResponse.success(evalScoringFacadeService.listResults(scoringId));
    }

    /** What waits for the second judge, without an earlier verdict or why it waits. */
    @GetMapping("/scorings/{scoringId}/waiting")
    public ApiResponse<List<EvalWaitingItemVO>> listEvalScoringWaiting(@PathVariable UUID scoringId) {
        return ApiResponse.success(evalScoringFacadeService.listWaiting(scoringId));
    }

    /** Stores the second judge's final verdict on a waiting item and returns its case as it reads now. */
    @PostMapping("/scorings/{scoringId}/waiting/{itemId}")
    public ApiResponse<EvalScoredCaseVO> settleEvalScoringItem(@PathVariable UUID scoringId, @PathVariable UUID itemId,
                                                               @Valid @RequestBody SettleVerdictRequest request) {
        return ApiResponse.success(evalScoringFacadeService.settle(scoringId, itemId, request));
    }

}
