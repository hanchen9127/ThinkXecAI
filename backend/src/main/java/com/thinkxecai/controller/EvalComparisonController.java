package com.thinkxecai.controller;

import com.thinkxecai.common.ApiResponse;
import com.thinkxecai.model.vo.EvalComparisonVO;
import com.thinkxecai.service.EvalComparisonService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Completed scorings of one dataset side by side, on the cases all of them scored (ADR 101). */
@RestController
@RequestMapping("/api/eval")
@RequiredArgsConstructor
public class EvalComparisonController {

    private final EvalComparisonService evalComparisonService;

    /**
     * Two or three completed scorings, named as {@code scorings=<id>,<id>}: retrieval, answers, trajectory and cost
     * over all shared cases, by question type and by difficulty.
     */
    @GetMapping("/comparisons")
    public ApiResponse<EvalComparisonVO> compareEvalScorings(@RequestParam(required = false) List<UUID> scorings) {
        return ApiResponse.success(evalComparisonService.compare(scorings));
    }

}
