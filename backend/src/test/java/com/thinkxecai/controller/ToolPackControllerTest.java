package com.thinkxecai.controller;

import com.thinkxecai.model.vo.ToolPackToolVO;
import com.thinkxecai.model.vo.ToolPackVO;
import com.thinkxecai.service.ToolPackFacadeService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.hamcrest.Matchers.hasSize;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The exact {@code data} shape of {@code GET /api/tool-packs} (ADR 083); the service is mocked. */
@WebMvcTest(ToolPackController.class)
class ToolPackControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ToolPackFacadeService service;

    // Scenario: The payment platform pack is listed (its shape)
    @Test
    void listReturnsEachPackWithItsTools() throws Exception {
        when(service.listToolPacks()).thenReturn(List.of(new ToolPackVO("records", "Records", "Reads records.",
                List.of(new ToolPackToolVO("get_record", "query_records", "Reads one record.")))));

        mockMvc.perform(get("/api/tool-packs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].name").value("records"))
                .andExpect(jsonPath("$.data[0].label").value("Records"))
                .andExpect(jsonPath("$.data[0].description").value("Reads records."))
                .andExpect(jsonPath("$.data[0].*", hasSize(4)))
                .andExpect(jsonPath("$.data[0].tools[0].name").value("get_record"))
                .andExpect(jsonPath("$.data[0].tools[0].group").value("query_records"))
                .andExpect(jsonPath("$.data[0].tools[0].description").value("Reads one record."))
                .andExpect(jsonPath("$.data[0].tools[0].*", hasSize(3)));

        verify(service).listToolPacks();
        verifyNoMoreInteractions(service);
    }

}
