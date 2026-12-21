package com.thinkxecai.controller;

import com.thinkxecai.common.ApiResponse;
import com.thinkxecai.model.request.StartEvalRunRequest;
import com.thinkxecai.model.vo.EvalCaseResultsVO;
import com.thinkxecai.model.vo.EvalRunReportVO;
import com.thinkxecai.model.vo.EvalRunVO;
import com.thinkxecai.service.EvalReportService;
import com.thinkxecai.service.EvalResultService;
import com.thinkxecai.service.EvalRunFacadeService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/eval/runs")
@RequiredArgsConstructor
public class EvalRunController {

    private final EvalRunFacadeService evalRunFacadeService;
    private final EvalReportService evalReportService;
    private final EvalResultService evalResultService;

    /**
     * Starts an evaluation run in the background, of retrieval strategies (ADR 079) or of an Agentic agent (ADR 097).
     * Answers at once with the run, RUNNING; read it with GET until it is COMPLETED, FAILED, or STOPPED.
     */
    @PostMapping
    public ApiResponse<EvalRunVO> startEvalRun(@Valid @RequestBody StartEvalRunRequest request) {
        return ApiResponse.success(evalRunFacadeService.startRun(request));
    }

    /** The runs of a dataset, or every run without {@code datasetId}, latest first. */
    @GetMapping
    public ApiResponse<List<EvalRunVO>> listEvalRuns(@RequestParam(required = false) UUID datasetId) {
        return ApiResponse.success(evalRunFacadeService.listRuns(datasetId));
    }

    /** A run's status, its counts, and what it measured. */
    @GetMapping("/{runId}")
    public ApiResponse<EvalRunVO> getEvalRun(@PathVariable UUID runId) {
        return ApiResponse.success(evalRunFacadeService.getRun(runId));
    }

    /** A completed or stopped run's metrics per strategy and k, overall and by question type. */
    @GetMapping("/{runId}/report")
    public ApiResponse<EvalRunReportVO> getEvalRunReport(@PathVariable UUID runId) {
        return ApiResponse.success(evalReportService.getReport(runId));
    }

    /**
     * A completed or stopped run's results per case for one strategy and k; with {@code missesOnly}, only the measured
     * cases that found nothing relevant in their top k.
     */
    @GetMapping("/{runId}/results")
    public ApiResponse<EvalCaseResultsVO> getEvalRunResults(@PathVariable UUID runId,
                                                            @RequestParam(required = false) String strategy,
                                                            @RequestParam(required = false) Integer k,
                                                            @RequestParam(defaultValue = "false") boolean missesOnly) {
        return ApiResponse.success(evalResultService.getCaseResults(runId, strategy, k, missesOnly));
    }

    /** Stops a running run before its next case; a run that is not running is returned as it is. */
    @PostMapping("/{runId}/stop")
    public ApiResponse<EvalRunVO> stopEvalRun(@PathVariable UUID runId) {
        return ApiResponse.success(evalRunFacadeService.stopRun(runId));
    }

}
