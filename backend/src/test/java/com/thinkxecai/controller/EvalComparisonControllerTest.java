package com.thinkxecai.controller;

import com.thinkxecai.exception.BizException;
import com.thinkxecai.model.vo.EvalComparisonVO;
import com.thinkxecai.service.EvalComparisonService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/** The comparison's path and how it reads the scorings named (spec evaluation, ADR 101). */
@WebMvcTest(EvalComparisonController.class)
class EvalComparisonControllerTest {

    private static final UUID FIRST = UUID.fromString("4b1e6c2a-8d3f-4e5a-9b7c-1d2e3f4a5b6c");
    private static final UUID SECOND = UUID.fromString("9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private EvalComparisonService service;

    @Test
    void theScoringsAreReadInTheOrderNamed() throws Exception {
        when(service.compare(List.of(SECOND, FIRST))).thenReturn(new EvalComparisonVO("d", 2, List.of()));

        mockMvc.perform(get("/api/eval/comparisons").param("scorings", SECOND + "," + FIRST))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.sharedCases").value(2));
        verify(service).compare(List.of(SECOND, FIRST));
    }

    @Test
    void aRefusalIsGivenWithItsCodeAndMessage() throws Exception {
        when(service.compare(any())).thenThrow(new BizException(400, "Compare two or three scorings."));

        mockMvc.perform(get("/api/eval/comparisons"))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("Compare two or three scorings."));
    }

}
