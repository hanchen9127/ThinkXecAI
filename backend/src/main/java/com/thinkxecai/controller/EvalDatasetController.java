package com.thinkxecai.controller;

import com.thinkxecai.common.ApiResponse;
import com.thinkxecai.model.CaseSplit;
import com.thinkxecai.model.QuestionType;
import com.thinkxecai.model.vo.EvalCaseSummaryVO;
import com.thinkxecai.model.vo.EvalCaseVO;
import com.thinkxecai.model.vo.EvalDatasetVO;
import com.thinkxecai.service.EvalDatasetFacadeService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Evaluation datasets and their cases, read as stored. */
@RestController
@RequestMapping("/api/eval")
@RequiredArgsConstructor
public class EvalDatasetController {

    private final EvalDatasetFacadeService evalDatasetFacadeService;

    /** Every dataset with its knowledge bases and case counts, newest first. */
    @GetMapping("/datasets")
    public ApiResponse<List<EvalDatasetVO>> listEvalDatasets() {
        return ApiResponse.success(evalDatasetFacadeService.listDatasets());
    }

    @GetMapping("/datasets/{datasetId}")
    public ApiResponse<EvalDatasetVO> getEvalDataset(@PathVariable UUID datasetId) {
        return ApiResponse.success(evalDatasetFacadeService.getDataset(datasetId));
    }

    /**
     * The dataset's cases by external id; each filter, repeated for several values, restricts as a run's filters do.
     */
    @GetMapping("/datasets/{datasetId}/cases")
    public ApiResponse<List<EvalCaseSummaryVO>> listEvalCases(
            @PathVariable UUID datasetId,
            @RequestParam(required = false) List<QuestionType> questionTypes,
            @RequestParam(required = false) List<CaseSplit> splits,
            @RequestParam(required = false) List<Integer> difficulties) {
        return ApiResponse.success(evalDatasetFacadeService.listCases(datasetId, questionTypes, splits,
                difficulties));
    }

    /** One case with its document evidence and the chunks it aligned to. */
    @GetMapping("/cases/{caseId}")
    public ApiResponse<EvalCaseVO> getEvalCase(@PathVariable UUID caseId) {
        return ApiResponse.success(evalDatasetFacadeService.getCase(caseId));
    }

}
