package com.thinkxecai.controller;

import com.thinkxecai.config.FixedEmbeddingIdentityConfig;
import com.thinkxecai.model.CaseSplit;
import com.thinkxecai.model.QuestionType;
import com.thinkxecai.model.request.StartEvalRunRequest;
import com.thinkxecai.model.vo.ChunkRefVO;
import com.thinkxecai.model.vo.EvalCaseResultsVO.CaseResultVO;
import com.thinkxecai.model.vo.EvalCaseResultsVO.RankedSectionVO;
import com.thinkxecai.model.vo.EvalCaseResultsVO.RelevantSectionVO;
import com.thinkxecai.model.vo.EvalCaseResultsVO;
import com.thinkxecai.model.vo.EvalRunAgentVO;
import com.thinkxecai.model.vo.EvalRunFiltersVO;
import com.thinkxecai.model.vo.EvalRunReportVO;
import com.thinkxecai.model.vo.EvalRunVO;
import com.thinkxecai.model.vo.KbChunkCountVO;
import com.thinkxecai.service.EvalReportService;
import com.thinkxecai.service.EvalResultService;
import com.thinkxecai.service.EvalRunFacadeService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/** The paths, the request's checks, and the exact {@code data} shape of the run endpoints (spec evaluation). */
@WebMvcTest(EvalRunController.class)
class EvalRunControllerTest {

    private static final String ID = "4b1e6c2a-8d3f-4e5a-9b7c-1d2e3f4a5b6c";
    private static final String DATASET = "9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private EvalRunFacadeService service;

    @MockitoBean
    private EvalReportService reports;

    @MockitoBean
    private EvalResultService results;

    // Scenario: A run starts in the background (the request as read, and the started run's body)
    @Test
    void aStartedRunAnswersWithItsIdAndRunning() throws Exception {
        when(service.startRun(any())).thenReturn(EvalRunVO.builder()
                .id(ID).datasetId(DATASET).releaseId("fixture-bench-v1").manifestSha256("abc")
                .strategies(List.of("naive")).kValues(List.of(3, 5))
                .filters(new EvalRunFiltersVO(null, List.of(CaseSplit.DEV), null))
                .status(EvalRunVO.Status.RUNNING).casesTotal(8).casesDone(0)
                .startedAt(LocalDateTime.of(2026, 12, 8, 10, 0, 0)).build());

        mockMvc.perform(post("/api/eval/runs").contentType(MediaType.APPLICATION_JSON).content("""
                        {"datasetId": "%s", "strategies": ["naive"], "kValues": [3, 5], "splits": ["DEV"]}"""
                        .formatted(DATASET)))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(ID))
                .andExpect(jsonPath("$.data.status").value("RUNNING"))
                .andExpect(jsonPath("$.data.kValues[1]").value(5))
                .andExpect(jsonPath("$.data.kvalues").doesNotExist())
                .andExpect(jsonPath("$.data.filters.splits[0]").value("DEV"))
                .andExpect(jsonPath("$.data.filters.questionTypes").doesNotExist())
                .andExpect(jsonPath("$.data.embeddingIdentity").doesNotExist())
                .andExpect(jsonPath("$.data.casesTotal").value(8))
                .andExpect(jsonPath("$.data.startedAt").value("2026-12-08T10:00:00"));

        ArgumentCaptor<StartEvalRunRequest> request = ArgumentCaptor.forClass(StartEvalRunRequest.class);
        verify(service).startRun(request.capture());
        assertThat(request.getValue().datasetId()).isEqualTo(UUID.fromString(DATASET));
        assertThat(request.getValue().kValues()).containsExactly(3, 5);
        assertThat(request.getValue().splits()).containsExactly(CaseSplit.DEV);
        assertThat(request.getValue().questionTypes()).isNull();
    }

    // Scenario: A completed run says what it measured (its body)
    @Test
    void aRunCarriesItsEmbeddingIdentityAndKnowledgeBases() throws Exception {
        when(service.getRun(UUID.fromString(ID))).thenReturn(EvalRunVO.builder()
                .id(ID).datasetId(DATASET).strategies(List.of("naive", "hybrid")).kValues(List.of(3))
                .strategySettings(Map.of("naive", Map.of(),
                        "hybrid", Map.of("candidates", 50, "rerankCandidates", 30)))
                .filters(new EvalRunFiltersVO(null, null, null))
                .embeddingIdentity(FixedEmbeddingIdentityConfig.TEST_IDENTITY)
                .knowledgeBases(List.of(new KbChunkCountVO(DATASET, "fixture · policies", 42)))
                .status(EvalRunVO.Status.COMPLETED).casesTotal(8).casesDone(8)
                .startedAt(LocalDateTime.of(2026, 12, 8, 10, 0, 0))
                .finishedAt(LocalDateTime.of(2026, 12, 8, 10, 1, 0)).build());

        mockMvc.perform(get("/api/eval/runs/" + ID))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.status").value("COMPLETED"))
                .andExpect(jsonPath("$.data.strategySettings.hybrid.candidates").value(50))
                .andExpect(jsonPath("$.data.strategySettings.hybrid.rerankCandidates").value(30))
                .andExpect(jsonPath("$.data.strategySettings.naive").isEmpty())
                .andExpect(jsonPath("$.data.embeddingIdentity.model").value("bge-m3"))
                .andExpect(jsonPath("$.data.embeddingIdentity.digest").value("sha256:test"))
                .andExpect(jsonPath("$.data.embeddingIdentity.dimensions").value(1024))
                .andExpect(jsonPath("$.data.embeddingIdentity.input").value("title"))
                .andExpect(jsonPath("$.data.knowledgeBases[0].kbName").value("fixture · policies"))
                .andExpect(jsonPath("$.data.knowledgeBases[0].chunks").value(42))
                .andExpect(jsonPath("$.data.casesDone").value(8))
                .andExpect(jsonPath("$.data.finishedAt").value("2026-12-08T10:01:00"));
    }

    // Scenario: The report by question type (its body: metrics by name; none for a type with no measured case)
    @Test
    void aReportGivesEachMetricByNameAtEachK() throws Exception {
        Map<String, Double> metrics = new LinkedHashMap<>();
        metrics.put("recall", 0.5833);
        metrics.put("ndcg", 0.4920);
        when(reports.getReport(UUID.fromString(ID))).thenReturn(new EvalRunReportVO(ID, EvalRunVO.Status.STOPPED,
                List.of(new EvalRunReportVO.StrategyReportVO("naive", List.of(new EvalRunReportVO.KReportVO(3,
                        new EvalRunReportVO.MeansVO(6, 2, metrics, null),
                        List.of(new EvalRunReportVO.QuestionTypeMeansVO(QuestionType.MULTI_HOP, 2, 0, metrics, null),
                                new EvalRunReportVO.QuestionTypeMeansVO(QuestionType.TEMPORAL_VERSIONED, 0, 2,
                                        null, null)))))), null));

        mockMvc.perform(get("/api/eval/runs/" + ID + "/report"))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.runId").value(ID))
                .andExpect(jsonPath("$.data.status").value("STOPPED"))
                .andExpect(jsonPath("$.data.strategies[0].strategy").value("naive"))
                .andExpect(jsonPath("$.data.strategies[0].byK[0].k").value(3))
                .andExpect(jsonPath("$.data.strategies[0].byK[0].overall.measured").value(6))
                .andExpect(jsonPath("$.data.strategies[0].byK[0].overall.notMeasured").value(2))
                .andExpect(jsonPath("$.data.strategies[0].byK[0].overall.metrics.recall").value(0.5833))
                .andExpect(jsonPath("$.data.strategies[0].byK[0].overall.metrics.ndcg").value(0.492))
                .andExpect(jsonPath("$.data.strategies[0].byK[0].byQuestionType[0].questionType").value("MULTI_HOP"))
                .andExpect(jsonPath("$.data.strategies[0].byK[0].byQuestionType[1].metrics").value(nullValue()));
    }

    @Test
    void aStopAnswersWithTheRun() throws Exception {
        when(service.stopRun(UUID.fromString(ID))).thenReturn(EvalRunVO.builder()
                .id(ID).status(EvalRunVO.Status.RUNNING).build());

        mockMvc.perform(post("/api/eval/runs/" + ID + "/stop"))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.status").value("RUNNING"));
    }

    // Scenarios: A k out of range is refused; an empty list; an unknown filter value
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "\"strategies\": [\"naive\"], \"kValues\": [3, 0]           | kValues[1]",
            "\"strategies\": [\"naive\"], \"kValues\": [21]             | kValues[0]",
            "\"strategies\": [\"naive\"], \"kValues\": []               | kValues",
            "\"strategies\": [], \"kValues\": [3]                       | strategies",
            "\"strategies\": [\" \"], \"kValues\": [3]                  | strategies[0]",
            "\"strategies\": [\"naive\"], \"kValues\": [3], \"splits\": [] | splits",
            "\"strategies\": [\"naive\"], \"kValues\": [3], \"difficulties\": [6] | difficulties[0]",
            "\"strategies\": [\"naive\"], \"kValues\": [3], \"questionTypes\": [\"OPEN\"] | questionTypes[0]"})
    void anInvalidRequestIsRefusedNamingTheFieldAndStartsNothing(String body, String field) throws Exception {
        mockMvc.perform(post("/api/eval/runs").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"datasetId\": \"" + DATASET + "\", " + body + "}"))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith(field + ":")));

        verify(service, never()).startRun(any());
    }

    // Scenario: An Agentic run starts in the background (the request as read, and the run's agent in the body)
    @Test
    void anAgenticRunIsStartedWithAnAgentAlone() throws Exception {
        when(service.startRun(any())).thenReturn(EvalRunVO.builder()
                .id(ID).datasetId(DATASET).kind(EvalRunVO.Kind.AGENT)
                .agent(new EvalRunAgentVO(ID, "Support", "AGENTIC", "deepseek-chat", List.of("records"), 12, 30))
                .strategies(List.of("agentic")).kValues(List.of(3, 5, 10))
                .status(EvalRunVO.Status.RUNNING).build());

        mockMvc.perform(post("/api/eval/runs").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"datasetId\": \"" + DATASET + "\", \"agentId\": \"" + ID + "\"}"))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.kind").value("AGENT"))
                .andExpect(jsonPath("$.data.agent.name").value("Support"))
                .andExpect(jsonPath("$.data.agent.ragMode").value("AGENTIC"))
                .andExpect(jsonPath("$.data.agent.model").value("deepseek-chat"))
                .andExpect(jsonPath("$.data.agent.toolPacks[0]").value("records"))
                .andExpect(jsonPath("$.data.agent.maxModelCalls").value(12))
                .andExpect(jsonPath("$.data.agent.maxToolCalls").value(30));

        ArgumentCaptor<StartEvalRunRequest> request = ArgumentCaptor.forClass(StartEvalRunRequest.class);
        verify(service).startRun(request.capture());
        assertThat(request.getValue().agentId()).isEqualTo(UUID.fromString(ID));
        assertThat(request.getValue().strategies()).isNull();
        assertThat(request.getValue().kValues()).isNull();
    }

    @Test
    void aKOutOfRangeIsNamedOnce() throws Exception {
        mockMvc.perform(post("/api/eval/runs").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"datasetId\": \"" + DATASET + "\", \"strategies\": [\"naive\"], \"kValues\": [0]}"))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("kValues[0]: must be greater than or equal to 1"));
    }

    // Scenario: Repeats out of range (ADR 100)
    @Test
    void repeatsOutOfRangeAreRefused() throws Exception {
        for (String[] refused : new String[][] {{"0", "greater than or equal to 1"}, {"6", "less than or equal to 5"}}) {
            mockMvc.perform(post("/api/eval/runs").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"datasetId\": \"" + DATASET + "\", \"agentId\": \"" + ID + "\", \"repeats\": "
                                    + refused[0] + "}"))
                    .andExpect(jsonPath("$.code").value(400))
                    .andExpect(jsonPath("$.message").value("repeats: must be " + refused[1]));
        }
        verify(service, never()).startRun(any());
    }

    @Test
    void aRunWithoutADatasetIsRefused() throws Exception {
        mockMvc.perform(post("/api/eval/runs").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"strategies\": [\"naive\"], \"kValues\": [3]}"))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("datasetId:")));
    }


    // Scenario: Two runs of one dataset (the filter as bound)
    @Test
    void runsAreListedByDataset() throws Exception {
        when(service.listRuns(UUID.fromString(DATASET))).thenReturn(List.of(EvalRunVO.builder()
                .id(ID).datasetId(DATASET).status(EvalRunVO.Status.STOPPED).build()));
        when(service.listRuns(null)).thenReturn(List.of());

        mockMvc.perform(get("/api/eval/runs").param("datasetId", DATASET))
                .andExpect(jsonPath("$.data[0].id").value(ID))
                .andExpect(jsonPath("$.data[0].status").value("STOPPED"));
        mockMvc.perform(get("/api/eval/runs"))
                .andExpect(jsonPath("$.data").isEmpty());
    }

    // Scenario: A hit is marked in the ranking (the parameters as bound, and the body's shape)
    @Test
    void perCaseResultsBindTheirParametersAndKeepTheirShape() throws Exception {
        String chunk = "1c2d3e4f-5a6b-4c7d-8e9f-0a1b2c3d4e5f";
        Map<String, Double> metrics = new LinkedHashMap<>();
        metrics.put("recall", 1.0);
        metrics.put("precision", 0.3333);
        when(results.getCaseResults(UUID.fromString(ID), "naive", 3, true)).thenReturn(new EvalCaseResultsVO(ID,
                "naive", 3, true, List.of(new CaseResultVO("c-1", 1, "Q-1", "Which station?", QuestionType.MULTI_HOP, 2,
                CaseSplit.DEV, true, metrics,
                List.of(new RelevantSectionVO(new ChunkRefVO(chunk, "Deposit refunds", "deposits.md", "policies"), 2)),
                List.of(new RankedSectionVO(1, new ChunkRefVO("c-x", null, null, null), false)), null))));

        mockMvc.perform(get("/api/eval/runs/" + ID + "/results")
                        .param("strategy", "naive").param("k", "3").param("missesOnly", "true"))
                .andExpect(jsonPath("$.data.strategy").value("naive"))
                .andExpect(jsonPath("$.data.k").value(3))
                .andExpect(jsonPath("$.data.missesOnly").value(true))
                .andExpect(jsonPath("$.data.cases[0].externalId").value("Q-1"))
                .andExpect(jsonPath("$.data.cases[0].measured").value(true))
                .andExpect(jsonPath("$.data.cases[0].metrics.recall").value(1.0))
                .andExpect(jsonPath("$.data.cases[0].relevant[0].chunk.chunkId").value(chunk))
                .andExpect(jsonPath("$.data.cases[0].relevant[0].rank").value(2))
                .andExpect(jsonPath("$.data.cases[0].ranked[0].rank").value(1))
                .andExpect(jsonPath("$.data.cases[0].ranked[0].chunk.title").value(nullValue()))
                .andExpect(jsonPath("$.data.cases[0].ranked[0].relevant").value(false));
    }

    @Test
    void perCaseResultsDefaultToAllCasesAndRefuseAKThatIsNotANumber() throws Exception {
        when(results.getCaseResults(UUID.fromString(ID), "naive", 3, false))
                .thenReturn(new EvalCaseResultsVO(ID, "naive", 3, false, List.of()));

        mockMvc.perform(get("/api/eval/runs/" + ID + "/results").param("strategy", "naive").param("k", "3"))
                .andExpect(jsonPath("$.data.missesOnly").value(false));
        mockMvc.perform(get("/api/eval/runs/" + ID + "/results").param("strategy", "naive").param("k", "three"))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("k: invalid value"));
    }
}
