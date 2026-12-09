package com.thinkxecai.controller;

import com.thinkxecai.common.ApiResponse;
import com.thinkxecai.model.vo.BenchmarkImportVO;
import com.thinkxecai.service.BenchmarkImportFacadeService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/benchmark/import")
@RequiredArgsConstructor
public class BenchmarkImportController {

    private final BenchmarkImportFacadeService benchmarkImportFacadeService;

    /**
     * Imports the benchmark release in THINKXECAI_DATASET_PATH in the background (ADR 077). Answers at once with the
     * import, RUNNING; read it with GET until it is COMPLETED or FAILED.
     */
    @PostMapping
    public ApiResponse<BenchmarkImportVO> startBenchmarkImport() {
        return ApiResponse.success(benchmarkImportFacadeService.startImport());
    }

    /** Every import, the latest started first. */
    @GetMapping
    public ApiResponse<List<BenchmarkImportVO>> listBenchmarkImports() {
        return ApiResponse.success(benchmarkImportFacadeService.listImports());
    }

    /** An import's status, the reason it failed, and its report once completed. */
    @GetMapping("/{importId}")
    public ApiResponse<BenchmarkImportVO> getBenchmarkImport(@PathVariable UUID importId) {
        return ApiResponse.success(benchmarkImportFacadeService.getImport(importId));
    }

}
