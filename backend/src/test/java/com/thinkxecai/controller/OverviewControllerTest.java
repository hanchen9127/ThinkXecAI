package com.thinkxecai.controller;

import com.thinkxecai.model.vo.EvalRunVO;
import com.thinkxecai.model.vo.EvalScoringVO;
import com.thinkxecai.model.vo.OverviewVO;
import com.thinkxecai.service.OverviewService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The exact {@code data} shape of {@code GET /api/overview} (ADR 105); the service is mocked. */
@WebMvcTest(OverviewController.class)
class OverviewControllerTest {

    private static final LocalDateTime WHEN = LocalDateTime.of(2026, 12, 25, 9, 30);

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private OverviewService service;

    @Test
    void theSummaryHasItsFourPartsInTheEnvelope() throws Exception {
        Map<String, Integer> byMode = new LinkedHashMap<>();
        byMode.put("AGENTIC", 0);
        byMode.put("HYBRID", 1);
        byMode.put("NAIVE", 0);
        when(service.read()).thenReturn(new OverviewVO(
                new OverviewVO.AgentsVO(1, byMode, List.of(new OverviewVO.AgentItemVO("a1", "Docs", "HYBRID"))),
                new OverviewVO.ChatsVO(1, List.of(new OverviewVO.ChatItemVO("c1", "Rate limits", null, null, WHEN))),
                new OverviewVO.KnowledgeBasesVO(1, 12, List.of(new OverviewVO.KnowledgeBaseItemVO("k1", "Handbook",
                        12, 184))),
                new OverviewVO.EvaluationVO(1,
                        new OverviewVO.LatestRunVO("r1", "d1", "Benchmark", EvalRunVO.Kind.AGENT, "Docs", "HYBRID",
                                EvalRunVO.Status.COMPLETED, 240, 240, WHEN),
                        new OverviewVO.LatestScoringVO("s1", "r1", EvalScoringVO.Status.RUNNING, 3, 240, WHEN, null,
                                null, null))));

        mockMvc.perform(get("/api/overview"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.*", hasSize(4)))
                .andExpect(jsonPath("$.data.agents.total").value(1))
                .andExpect(jsonPath("$.data.agents.byMode.HYBRID").value(1))
                .andExpect(jsonPath("$.data.agents.byMode.AGENTIC").value(0))
                .andExpect(jsonPath("$.data.agents.items[0].ragMode").value("HYBRID"))
                .andExpect(jsonPath("$.data.chats.recent[0].title").value("Rate limits"))
                .andExpect(jsonPath("$.data.chats.recent[0].agentName").value(nullValue()))
                .andExpect(jsonPath("$.data.chats.recent[0].updatedAt").value("2026-12-25T09:30:00"))
                .andExpect(jsonPath("$.data.knowledgeBases.documents").value(12))
                .andExpect(jsonPath("$.data.knowledgeBases.items[0].sections").value(184))
                .andExpect(jsonPath("$.data.evaluation.datasets").value(1))
                .andExpect(jsonPath("$.data.evaluation.latestRun.kind").value("AGENT"))
                .andExpect(jsonPath("$.data.evaluation.latestRun.datasetName").value("Benchmark"))
                .andExpect(jsonPath("$.data.evaluation.latestRun.*", hasSize(10)))
                .andExpect(jsonPath("$.data.evaluation.latestScoring.status").value("RUNNING"))
                .andExpect(jsonPath("$.data.evaluation.latestScoring.passRate").value(nullValue()))
                .andExpect(jsonPath("$.data.evaluation.latestScoring.*", hasSize(9)));

        verify(service).read();
        verifyNoMoreInteractions(service);
    }

}
