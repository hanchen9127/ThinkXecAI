package com.thinkxecai.controller;

import com.thinkxecai.model.vo.RagModeVO;
import com.thinkxecai.service.RagModeFacadeService;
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

/** The exact {@code data} shape of {@code GET /api/rag-modes} (ADR 071); the service is mocked. */
@WebMvcTest(RagModeController.class)
class RagModeControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private RagModeFacadeService service;

    @Test
    void listReturnsEachModeWithItsLabelDescriptionAndDefaultMark() throws Exception {
        when(service.listRagModes()).thenReturn(List.of(
                new RagModeVO("NAIVE", "Naive", "Searches first.", true, false),
                new RagModeVO("OTHER", "Other", "Searches later.", false, true)));

        mockMvc.perform(get("/api/rag-modes"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data", hasSize(2)))
                .andExpect(jsonPath("$.data[0].name").value("NAIVE"))
                .andExpect(jsonPath("$.data[0].label").value("Naive"))
                .andExpect(jsonPath("$.data[0].description").value("Searches first."))
                // The key is isDefault, not the "default" a boolean getter would give.
                .andExpect(jsonPath("$.data[0].isDefault").value(true))
                .andExpect(jsonPath("$.data[1].isDefault").value(false))
                .andExpect(jsonPath("$.data[0].offersDataToolPacks").value(false))
                .andExpect(jsonPath("$.data[1].offersDataToolPacks").value(true))
                .andExpect(jsonPath("$.data[0].*", hasSize(5)));

        verify(service).listRagModes();
        verifyNoMoreInteractions(service);
    }

}
