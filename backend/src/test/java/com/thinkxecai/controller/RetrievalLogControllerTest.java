package com.thinkxecai.controller;

import com.thinkxecai.exception.BizException;
import com.thinkxecai.model.RetrievalLogEntry;
import com.thinkxecai.model.vo.DocumentMetadataVO;
import com.thinkxecai.model.vo.MetadataFilterVO;
import com.thinkxecai.model.vo.ProvenanceVO;
import com.thinkxecai.model.vo.RetrievalLogVO;
import com.thinkxecai.model.vo.RetrievedChunkVO;
import com.thinkxecai.service.RetrievalLogFacadeService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The path and the exact {@code data} shape of the retrieval log endpoint (spec retrieval-log); the service is mocked. */
@WebMvcTest(RetrievalLogController.class)
class RetrievalLogControllerTest {

    private static final String SESSION = "3c9e1a7b-2d4f-4a6b-8c0d-1e2f3a4b5c6d";
    private static final String QUESTION = "5e6f7a8b-9c0d-4e1f-a2b3-c4d5e6f7a8b9";
    private static final String KB = "7a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private RetrievalLogFacadeService service;

    private static RetrievalLogVO row(String id, String trigger, List<RetrievedChunkVO> chunks) {
        return RetrievalLogVO.builder()
                .id(id).sessionId(SESSION).triggerMessageId(trigger)
                .kind(RetrievalLogEntry.Kind.RETRIEVAL).mode("NAIVE").strategy("naive")
                .query("How many days do I have to return an item?")
                .filters(MetadataFilterVO.builder().docTypes(List.of()).errorCodes(List.of()).build())
                .kbIds(List.of(KB)).chunks(chunks).durationMs(84)
                .createdAt(LocalDateTime.of(2026, 12, 3, 9, 12, 5))
                .build();
    }

    // Scenarios: A listed row carries every field; A listed section
    @Test
    void aListedRowCarriesEveryField() throws Exception {
        RetrievedChunkVO section = RetrievedChunkVO.builder()
                .chunkId("11111111-1111-4111-8111-111111111111").documentId("22222222-2222-4222-8222-222222222222")
                .kbId(KB).title("Return window").content("Returns are accepted for 30 days.")
                .documentName("returns.md").kbName("Store policies").rank(1)
                .provenance(ProvenanceVO.builder().denseRank(1).build())
                .metadata(DocumentMetadataVO.builder().docType("policy").effectiveFrom(LocalDate.of(2026, 3, 1))
                        .apiVersions(List.of("v1", "v2")).errorCodes(List.of()).build())
                .build();
        when(service.listRetrievalLogBySession(UUID.fromString(SESSION)))
                .thenReturn(List.of(row("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa", QUESTION, List.of(section))));

        mockMvc.perform(get("/api/retrieval-log/session/" + SESSION))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].id").value("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"))
                .andExpect(jsonPath("$.data[0].sessionId").value(SESSION))
                .andExpect(jsonPath("$.data[0].triggerMessageId").value(QUESTION))
                .andExpect(jsonPath("$.data[0].toolMessageId").value(nullValue()))
                .andExpect(jsonPath("$.data[0].kind").value("RETRIEVAL"))
                .andExpect(jsonPath("$.data[0].mode").value("NAIVE"))
                .andExpect(jsonPath("$.data[0].strategy").value("naive"))
                .andExpect(jsonPath("$.data[0].toolName").value(nullValue()))
                .andExpect(jsonPath("$.data[0].query").value("How many days do I have to return an item?"))
                .andExpect(jsonPath("$.data[0].filters.effectiveAt").value(nullValue()))
                .andExpect(jsonPath("$.data[0].filters.apiVersion").value(nullValue()))
                .andExpect(jsonPath("$.data[0].filters.docTypes", hasSize(0)))
                .andExpect(jsonPath("$.data[0].filters.errorCodes", hasSize(0)))
                .andExpect(jsonPath("$.data[0].kbIds[0]").value(KB))
                .andExpect(jsonPath("$.data[0].recordIds").value(nullValue()))
                .andExpect(jsonPath("$.data[0].durationMs").value(84))
                .andExpect(jsonPath("$.data[0].createdAt").value("2026-12-03T09:12:05"))
                .andExpect(jsonPath("$.data[0].chunks[0].chunkId").value("11111111-1111-4111-8111-111111111111"))
                .andExpect(jsonPath("$.data[0].chunks[0].documentId").value("22222222-2222-4222-8222-222222222222"))
                .andExpect(jsonPath("$.data[0].chunks[0].kbId").value(KB))
                .andExpect(jsonPath("$.data[0].chunks[0].title").value("Return window"))
                .andExpect(jsonPath("$.data[0].chunks[0].content").value("Returns are accepted for 30 days."))
                .andExpect(jsonPath("$.data[0].chunks[0].documentName").value("returns.md"))
                .andExpect(jsonPath("$.data[0].chunks[0].kbName").value("Store policies"))
                .andExpect(jsonPath("$.data[0].chunks[0].rank").value(1))
                .andExpect(jsonPath("$.data[0].chunks[0].provenance.denseRank").value(1))
                .andExpect(jsonPath("$.data[0].chunks[0].provenance.keywordRank").value(nullValue()))
                .andExpect(jsonPath("$.data[0].chunks[0].provenance.fusedScore").value(nullValue()))
                .andExpect(jsonPath("$.data[0].chunks[0].provenance.rerankScore").value(nullValue()))
                .andExpect(jsonPath("$.data[0].chunks[0].metadata.docType").value("policy"))
                .andExpect(jsonPath("$.data[0].chunks[0].metadata.effectiveFrom").value("2026-03-01"))
                .andExpect(jsonPath("$.data[0].chunks[0].metadata.effectiveTo").value(nullValue()))
                .andExpect(jsonPath("$.data[0].chunks[0].metadata.apiVersions", hasSize(2)))
                .andExpect(jsonPath("$.data[0].chunks[0].metadata.errorCodes", hasSize(0)));
    }

    @Test
    void rowsKeepTheServicesOrder() throws Exception {
        String second = "6f7a8b9c-0d1e-4f2a-b3c4-d5e6f7a8b9c0";
        when(service.listRetrievalLogBySession(UUID.fromString(SESSION))).thenReturn(List.of(
                row("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa", QUESTION, List.of()),
                row("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb", second, List.of())));

        mockMvc.perform(get("/api/retrieval-log/session/" + SESSION))
                .andExpect(jsonPath("$.data[0].triggerMessageId").value(QUESTION))
                .andExpect(jsonPath("$.data[0].chunks", hasSize(0)))
                .andExpect(jsonPath("$.data[1].triggerMessageId").value(second));
    }

    @Test
    void aSessionWithoutRowsGetsAnEmptyList() throws Exception {
        when(service.listRetrievalLogBySession(UUID.fromString(SESSION))).thenReturn(List.of());

        mockMvc.perform(get("/api/retrieval-log/session/" + SESSION))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data", hasSize(0)));
    }

    // Scenario: An unknown session
    @Test
    void anUnknownSessionIs404() throws Exception {
        when(service.listRetrievalLogBySession(UUID.fromString(SESSION)))
                .thenThrow(new BizException(404, "Chat session not found"));

        mockMvc.perform(get("/api/retrieval-log/session/" + SESSION))
                .andExpect(jsonPath("$.code").value(404))
                .andExpect(jsonPath("$.message").value("Chat session not found"))
                .andExpect(jsonPath("$.data").value(nullValue()));
    }

    @Test
    void anIdThatIsNotAUuidIs400() throws Exception {
        mockMvc.perform(get("/api/retrieval-log/session/not-a-uuid"))
                .andExpect(jsonPath("$.code").value(400));

        verifyNoInteractions(service);
    }

}
