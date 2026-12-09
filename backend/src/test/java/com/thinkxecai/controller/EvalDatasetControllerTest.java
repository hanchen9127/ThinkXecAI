package com.thinkxecai.controller;

import com.thinkxecai.model.AlignmentStatus;
import com.thinkxecai.model.CaseSplit;
import com.thinkxecai.model.DatasetSource;
import com.thinkxecai.model.QuestionType;
import com.thinkxecai.model.vo.ChunkRefVO;
import com.thinkxecai.model.vo.EvalCaseSummaryVO;
import com.thinkxecai.model.vo.EvalCaseVO;
import com.thinkxecai.model.vo.EvalCaseVO.EvidenceVO;
import com.thinkxecai.model.vo.EvalDatasetVO;
import com.thinkxecai.model.vo.EvalDatasetVO.DatasetKbVO;
import com.thinkxecai.service.EvalDatasetFacadeService;
import com.thinkxecai.service.EvalRunFacadeService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/** The paths, the filters as bound, and the exact {@code data} shape of the dataset, case, and strategy reads. */
@WebMvcTest({EvalDatasetController.class, EvalStrategyController.class})
class EvalDatasetControllerTest {

    private static final String DATASET = "9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d";
    private static final String CASE = "4b1e6c2a-8d3f-4e5a-9b7c-1d2e3f4a5b6c";
    private static final String KB = "1c2d3e4f-5a6b-4c7d-8e9f-0a1b2c3d4e5f";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private EvalDatasetFacadeService service;

    @MockitoBean
    private EvalRunFacadeService runs;

    // Scenario: The imported fixture is listed
    @Test
    void datasetsAreListedWithTheirKnowledgeBasesAndCounts() throws Exception {
        when(service.listDatasets()).thenReturn(List.of(new EvalDatasetVO(DATASET, "fixture-bench-v1",
                DatasetSource.BENCHMARK, "fixture-bench-v1", "abc", LocalDateTime.of(2026, 12, 9, 3, 15),
                List.of(new DatasetKbVO(KB, "fixture-bench-v1 · policies")), 8, 7, 1)));

        mockMvc.perform(get("/api/eval/datasets"))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data[0].id").value(DATASET))
                .andExpect(jsonPath("$.data[0].source").value("BENCHMARK"))
                .andExpect(jsonPath("$.data[0].releaseId").value("fixture-bench-v1"))
                .andExpect(jsonPath("$.data[0].createdAt").value("2026-12-09T03:15:00"))
                .andExpect(jsonPath("$.data[0].knowledgeBases[0].kbId").value(KB))
                .andExpect(jsonPath("$.data[0].knowledgeBases[0].kbName").value("fixture-bench-v1 · policies"))
                .andExpect(jsonPath("$.data[0].cases").value(8))
                .andExpect(jsonPath("$.data[0].alignedCases").value(7))
                .andExpect(jsonPath("$.data[0].partialCases").value(1));
    }

    @Test
    void oneDatasetIsReadByItsId() throws Exception {
        when(service.getDataset(UUID.fromString(DATASET))).thenReturn(new EvalDatasetVO(DATASET, "mine",
                DatasetSource.MANUAL, null, null, LocalDateTime.of(2026, 12, 9, 3, 15), List.of(), 0, 0, 0));

        mockMvc.perform(get("/api/eval/datasets/" + DATASET))
                .andExpect(jsonPath("$.data.source").value("MANUAL"))
                .andExpect(jsonPath("$.data.releaseId").value(nullValue()))
                .andExpect(jsonPath("$.data.knowledgeBases").isEmpty());
    }

    // Scenario: Filtering by split and type (repeated parameters bind as lists)
    @Test
    void caseFiltersBindAsListsAndTheRowsKeepTheirShape() throws Exception {
        when(service.listCases(eq(UUID.fromString(DATASET)), eq(List.of(QuestionType.MULTI_HOP,
                QuestionType.SIMPLE_RETRIEVAL)), eq(List.of(CaseSplit.DEV)), isNull()))
                .thenReturn(List.of(new EvalCaseSummaryVO(CASE, "Q-2", "Which station?", QuestionType.MULTI_HOP, 3,
                        CaseSplit.DEV, DatasetSource.BENCHMARK, AlignmentStatus.PARTIAL, 2, 1)));

        mockMvc.perform(get("/api/eval/datasets/" + DATASET + "/cases")
                        .param("questionTypes", "MULTI_HOP", "SIMPLE_RETRIEVAL").param("splits", "DEV"))
                .andExpect(jsonPath("$.data[0].id").value(CASE))
                .andExpect(jsonPath("$.data[0].externalId").value("Q-2"))
                .andExpect(jsonPath("$.data[0].questionType").value("MULTI_HOP"))
                .andExpect(jsonPath("$.data[0].difficulty").value(3))
                .andExpect(jsonPath("$.data[0].split").value("DEV"))
                .andExpect(jsonPath("$.data[0].alignmentStatus").value("PARTIAL"))
                .andExpect(jsonPath("$.data[0].documentEvidence").value(2))
                .andExpect(jsonPath("$.data[0].alignedEvidence").value(1));
    }

    // An empty value reaches the service as null, which refuses it naming the filter (EvalDatasetServiceTest).
    @Test
    void anEmptyFilterValueBindsAsNull() throws Exception {
        mockMvc.perform(get("/api/eval/datasets/" + DATASET + "/cases").param("splits", "DEV", ""))
                .andExpect(jsonPath("$.code").value(200));
        verify(service).listCases(eq(UUID.fromString(DATASET)), isNull(), eq(Arrays.asList(CaseSplit.DEV, null)),
                isNull());
    }

    @Test
    void anUnknownQuestionTypeIsRefusedNamingTheFilter() throws Exception {
        mockMvc.perform(get("/api/eval/datasets/" + DATASET + "/cases").param("questionTypes", "TRIVIA"))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("questionTypes: invalid value"));
        verify(service, never()).listCases(any(), any(), any(), any());
    }

    // Scenario: A partial case shows why
    @Test
    void aCaseIsReadWithItsEvidence() throws Exception {
        when(service.getCase(UUID.fromString(CASE))).thenReturn(new EvalCaseVO(CASE, DATASET, "Q-2", "Which station?",
                QuestionType.MULTI_HOP, 3, CaseSplit.DEV, DatasetSource.BENCHMARK, AlignmentStatus.PARTIAL,
                LocalDateTime.of(2026, 4, 15, 9, 30), "v2", "Two.", List.of(
                new EvidenceVO("E-2", "D-1", "Damage photos", null, "NO_CHUNK_WITH_HEADING"),
                new EvidenceVO("E-3", "D-1", "Deposit refunds",
                        new ChunkRefVO(KB, "Deposit refunds", "deposits.md", "policies"), null))));

        mockMvc.perform(get("/api/eval/cases/" + CASE))
                .andExpect(jsonPath("$.data.datasetId").value(DATASET))
                .andExpect(jsonPath("$.data.asOf").value("2026-04-15T09:30:00"))
                .andExpect(jsonPath("$.data.referenceAnswer").value("Two."))
                .andExpect(jsonPath("$.data.documents[0].chunk").value(nullValue()))
                .andExpect(jsonPath("$.data.documents[0].reason").value("NO_CHUNK_WITH_HEADING"))
                .andExpect(jsonPath("$.data.documents[1].chunk.title").value("Deposit refunds"))
                .andExpect(jsonPath("$.data.documents[1].chunk.documentName").value("deposits.md"))
                .andExpect(jsonPath("$.data.documents[1].chunk.kbName").value("policies"))
                .andExpect(jsonPath("$.data.documents[1].reason").value(nullValue()));
    }

    // Scenario: Today's strategies
    @Test
    void theStrategiesAreListed() throws Exception {
        when(runs.listStrategies()).thenReturn(List.of("naive"));

        mockMvc.perform(get("/api/eval/strategies"))
                .andExpect(jsonPath("$.data[0]").value("naive"));
    }
}
