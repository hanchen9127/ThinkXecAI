package com.thinkxecai.controller;

import com.thinkxecai.conditions.ConditionChange;
import com.thinkxecai.datatool.ConditionField;
import com.thinkxecai.exception.BizException;
import com.thinkxecai.model.vo.CaseConditionEntryVO;
import com.thinkxecai.model.vo.ConditionChangeVO;
import com.thinkxecai.model.vo.ConditionValueVO;
import com.thinkxecai.service.CaseConditionFacadeService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The path and the exact {@code data} shape of the case conditions endpoint (spec case-conditions); the service is mocked. */
@WebMvcTest(CaseConditionController.class)
class CaseConditionControllerTest {

    private static final String SESSION = "3c9e1a7b-2d4f-4a6b-8c0d-1e2f3a4b5c6d";
    private static final String MESSAGE = "5e6f7a8b-9c0d-4e1f-a2b3-c4d5e6f7a8b9";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CaseConditionFacadeService service;

    @Test
    void anEntryCarriesItsMessageItsChangesAndTheConditionsAfterIt() throws Exception {
        when(service.listCaseConditionsBySession(UUID.fromString(SESSION))).thenReturn(List.of(
                CaseConditionEntryVO.builder()
                        .messageId(MESSAGE)
                        .failed(false)
                        .changes(List.of(
                                ConditionChangeVO.builder().field("environment").kind(ConditionField.Kind.SCOPE)
                                        .value("production").action(ConditionChange.Action.SET).replaces("sandbox")
                                        .build(),
                                ConditionChangeVO.builder().field("paymentId").kind(ConditionField.Kind.ID)
                                        .value("pay_A1").action(ConditionChange.Action.CLEAR).build()))
                        .conditions(List.of(new ConditionValueVO("environment", List.of("production"))))
                        .build()));

        mockMvc.perform(get("/api/case-conditions/session/" + SESSION))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].messageId").value(MESSAGE))
                .andExpect(jsonPath("$.data[0].failed").value(false))
                .andExpect(jsonPath("$.data[0].changes[0].field").value("environment"))
                .andExpect(jsonPath("$.data[0].changes[0].kind").value("SCOPE"))
                .andExpect(jsonPath("$.data[0].changes[0].value").value("production"))
                .andExpect(jsonPath("$.data[0].changes[0].action").value("SET"))
                .andExpect(jsonPath("$.data[0].changes[0].replaces").value("sandbox"))
                .andExpect(jsonPath("$.data[0].changes[1].action").value("CLEAR"))
                .andExpect(jsonPath("$.data[0].changes[1].replaces").value(nullValue()))
                .andExpect(jsonPath("$.data[0].conditions[0].field").value("environment"))
                .andExpect(jsonPath("$.data[0].conditions[0].values[0]").value("production"));
    }

    @Test
    void anUnknownSessionIs404() throws Exception {
        when(service.listCaseConditionsBySession(UUID.fromString(SESSION)))
                .thenThrow(new BizException(404, "Chat session not found"));

        mockMvc.perform(get("/api/case-conditions/session/" + SESSION))
                .andExpect(jsonPath("$.code").value(404))
                .andExpect(jsonPath("$.message").value("Chat session not found"))
                .andExpect(jsonPath("$.data").value(nullValue()));
    }

}
