package com.thinkxecai.controller;

import com.thinkxecai.common.ApiResponse;
import com.thinkxecai.service.EvalRunFacadeService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** The retrieval strategies a run can use. */
@RestController
@RequestMapping("/api/eval/strategies")
@RequiredArgsConstructor
public class EvalStrategyController {

    private final EvalRunFacadeService evalRunFacadeService;

    /** The registered strategies' names, in name order. */
    @GetMapping
    public ApiResponse<List<String>> listEvalStrategies() {
        return ApiResponse.success(evalRunFacadeService.listStrategies());
    }

}
