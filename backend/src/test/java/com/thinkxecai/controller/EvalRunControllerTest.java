package com.thinkxecai.controller;

import com.thinkxecai.config.FixedEmbeddingIdentityConfig;
import com.thinkxecai.model.CaseSplit;
import com.thinkxecai.model.request.StartEvalRunRequest;
import com.thinkxecai.model.vo.EvalRunFiltersVO;
import com.thinkxecai.model.vo.EvalRunVO;
import com.thinkxecai.model.vo.KbChunkCountVO;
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
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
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
                .id(ID).datasetId(DATASET).strategies(List.of("naive")).kValues(List.of(3))
                .filters(new EvalRunFiltersVO(null, null, null))
                .embeddingIdentity(FixedEmbeddingIdentityConfig.TEST_IDENTITY)
                .knowledgeBases(List.of(new KbChunkCountVO(DATASET, "fixture · policies", 42)))
                .status(EvalRunVO.Status.COMPLETED).casesTotal(8).casesDone(8)
                .startedAt(LocalDateTime.of(2026, 12, 8, 10, 0, 0))
                .finishedAt(LocalDateTime.of(2026, 12, 8, 10, 1, 0)).build());

        mockMvc.perform(get("/api/eval/runs/" + ID))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.status").value("COMPLETED"))
                .andExpect(jsonPath("$.data.embeddingIdentity.model").value("bge-m3"))
                .andExpect(jsonPath("$.data.embeddingIdentity.digest").value("sha256:test"))
                .andExpect(jsonPath("$.data.embeddingIdentity.dimensions").value(1024))
                .andExpect(jsonPath("$.data.embeddingIdentity.input").value("title"))
                .andExpect(jsonPath("$.data.knowledgeBases[0].kbName").value("fixture · policies"))
                .andExpect(jsonPath("$.data.knowledgeBases[0].chunks").value(42))
                .andExpect(jsonPath("$.data.casesDone").value(8))
                .andExpect(jsonPath("$.data.finishedAt").value("2026-12-08T10:01:00"));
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

    @Test
    void aKOutOfRangeIsNamedOnce() throws Exception {
        mockMvc.perform(post("/api/eval/runs").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"datasetId\": \"" + DATASET + "\", \"strategies\": [\"naive\"], \"kValues\": [0]}"))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("kValues[0]: must be greater than or equal to 1"));
    }

    @Test
    void aRunWithoutADatasetIsRefused() throws Exception {
        mockMvc.perform(post("/api/eval/runs").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"strategies\": [\"naive\"], \"kValues\": [3]}"))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("datasetId:")));
    }
}
