package com.thinkxecai.controller;

import com.thinkxecai.benchmark.EvidenceAligner;
import com.thinkxecai.exception.BizException;
import com.thinkxecai.model.vo.BenchmarkImportReportVO;
import com.thinkxecai.model.vo.BenchmarkImportVO;
import com.thinkxecai.model.vo.UnalignedEvidenceVO;
import com.thinkxecai.service.BenchmarkImportFacadeService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The paths and the exact {@code data} shape of the benchmark import endpoints (spec benchmark-import); the service is mocked. */
@WebMvcTest(BenchmarkImportController.class)
class BenchmarkImportControllerTest {

    private static final String ID = "4b1e6c2a-8d3f-4e5a-9b7c-1d2e3f4a5b6c";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private BenchmarkImportFacadeService service;

    // Scenario: An intact release is accepted (the started import's body)
    @Test
    void aStartedImportAnswersWithItsIdAndRunning() throws Exception {
        when(service.startImport()).thenReturn(BenchmarkImportVO.builder()
                .id(ID).releaseId("fixture-bench-v1").status(BenchmarkImportVO.Status.RUNNING)
                .startedAt(LocalDateTime.of(2026, 12, 6, 10, 0, 0)).build());

        mockMvc.perform(post("/api/benchmark/import"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(ID))
                .andExpect(jsonPath("$.data.releaseId").value("fixture-bench-v1"))
                .andExpect(jsonPath("$.data.status").value("RUNNING"))
                .andExpect(jsonPath("$.data.datasetId").doesNotExist())
                .andExpect(jsonPath("$.data.report").doesNotExist())
                .andExpect(jsonPath("$.data.startedAt").value("2026-12-06T10:00:00"));
    }

    @Test
    void aCompletedImportCarriesItsReport() throws Exception {
        when(service.getImport(UUID.fromString(ID))).thenReturn(BenchmarkImportVO.builder()
                .id(ID).releaseId("fixture-bench-v1").datasetId("9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d")
                .status(BenchmarkImportVO.Status.COMPLETED)
                .report(BenchmarkImportReportVO.builder().knowledgeBases(5).documents(10).cases(8).alignedCases(6)
                        .partialCases(2).unaligned(List.of(new UnalignedEvidenceVO("FX-Q-007", "doc:FX-DOC-006#c004",
                                EvidenceAligner.Reason.NO_CHUNK_WITH_HEADING)))
                        .records(Map.of("payment", 3)).build())
                .startedAt(LocalDateTime.of(2026, 12, 6, 10, 0, 0))
                .finishedAt(LocalDateTime.of(2026, 12, 6, 10, 3, 0)).build());

        mockMvc.perform(get("/api/benchmark/import/" + ID))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.status").value("COMPLETED"))
                .andExpect(jsonPath("$.data.report.cases").value(8))
                .andExpect(jsonPath("$.data.report.alignedCases").value(6))
                .andExpect(jsonPath("$.data.report.partialCases").value(2))
                .andExpect(jsonPath("$.data.report.unaligned[0].caseId").value("FX-Q-007"))
                .andExpect(jsonPath("$.data.report.unaligned[0].evidenceId").value("doc:FX-DOC-006#c004"))
                .andExpect(jsonPath("$.data.report.unaligned[0].reason").value("NO_CHUNK_WITH_HEADING"))
                .andExpect(jsonPath("$.data.report.records.payment").value(3))
                .andExpect(jsonPath("$.data.finishedAt").value("2026-12-06T10:03:00"));
    }

    @Test
    void aRefusalIsReturnedInTheEnvelope() throws Exception {
        when(service.startImport()).thenThrow(new BizException(400,
                "THINKXECAI_DATASET_PATH is not set; set it to the folder of a benchmark release."));

        mockMvc.perform(post("/api/benchmark/import"))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value(
                        "THINKXECAI_DATASET_PATH is not set; set it to the folder of a benchmark release."));
    }

    // Scenario: An unknown import id
    @Test
    void anUnknownIdIsNotFound() throws Exception {
        when(service.getImport(UUID.fromString(ID))).thenThrow(new BizException(404, "Benchmark import not found: " + ID));

        mockMvc.perform(get("/api/benchmark/import/" + ID)).andExpect(jsonPath("$.code").value(404));
    }

    @Test
    void anIdThatIsNotAUuidIsRefused() throws Exception {
        mockMvc.perform(get("/api/benchmark/import/not-a-uuid")).andExpect(jsonPath("$.code").value(400));
    }


    // Scenario: A completed import is listed with its report
    @Test
    void importsAreListed() throws Exception {
        when(service.listImports()).thenReturn(List.of(BenchmarkImportVO.builder()
                .id(ID).releaseId("fixture-bench-v1").status(BenchmarkImportVO.Status.COMPLETED)
                .startedAt(LocalDateTime.of(2026, 12, 9, 3, 15)).finishedAt(LocalDateTime.of(2026, 12, 9, 3, 16))
                .build()));

        mockMvc.perform(get("/api/benchmark/import"))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data[0].id").value(ID))
                .andExpect(jsonPath("$.data[0].status").value("COMPLETED"));
    }
}
