package com.thinkxecai.controller;

import com.thinkxecai.model.ChatOptions;
import com.thinkxecai.model.ChatOptionsInput;
import com.thinkxecai.model.request.CreateAgentRequest;
import com.thinkxecai.model.request.UpdateAgentRequest;
import com.thinkxecai.model.vo.AgentVO;
import com.thinkxecai.service.AgentFacadeService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Paths, validation, and the exact {@code data} shape of each endpoint (ISSUE-008); the service is mocked. */
@WebMvcTest(AgentController.class)
class AgentControllerTest {

    private static final UUID ID = UUID.fromString("0b6a1f2e-5c3d-4e7f-8a90-123456789abc");
    private static final UUID KB = UUID.fromString("7f8c2c1e-3a5b-4d6e-9f01-23456789abcd");
    private static final LocalDateTime CREATED = LocalDateTime.of(2026, 10, 7, 12, 0);

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AgentFacadeService service;

    @Test
    void listReturnsAnArrayOfAgents() throws Exception {
        when(service.listAgents()).thenReturn(List.of(vo("Research")));

        mockMvc.perform(get("/api/agents"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].id").value(ID.toString()))
                .andExpect(jsonPath("$.data[0].name").value("Research"))
                .andExpect(jsonPath("$.data[0].description").value("Research agent"))
                .andExpect(jsonPath("$.data[0].systemPrompt").value("Be brief."))
                .andExpect(jsonPath("$.data[0].model").value("deepseek-flash"))
                .andExpect(jsonPath("$.data[0].ragMode").value("NAIVE"))
                .andExpect(jsonPath("$.data[0].allowedTools[0]").value("dataBaseTool"))
                .andExpect(jsonPath("$.data[0].allowedKbs[0]").value(KB.toString()))
                .andExpect(jsonPath("$.data[0].chatOptions.temperature").value(0.7))
                .andExpect(jsonPath("$.data[0].chatOptions.topP").value(1.0))
                .andExpect(jsonPath("$.data[0].chatOptions.messageLength").value(10))
                .andExpect(jsonPath("$.data[0].createdAt").value("2026-10-07T12:00:00"))
                .andExpect(jsonPath("$.data[0].updatedAt").value("2026-10-07T12:00:00"));
    }

    @Test
    void createReturnsTheAgentObject() throws Exception {
        when(service.createAgent(any())).thenReturn(vo("Research"));

        send(post("/api/agents"), """
                {"name": "Research", "model": "deepseek-flash", "ragMode": "NAIVE", "allowedKbs": ["%s"],
                 "chatOptions": {"messageLength": 20}}""".formatted(KB))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(ID.toString()))
                .andExpect(jsonPath("$.data.chatOptions.messageLength").value(10));

        verify(service).createAgent(argThat((CreateAgentRequest request) ->
                request.getAllowedKbs().equals(List.of(KB))
                        && request.getRagMode().equals("NAIVE")
                        && request.getChatOptions().equals(ChatOptionsInput.builder().messageLength(20).build())));
    }

    @Test
    void createRequiresNameAndAKnownModel() throws Exception {
        send(post("/api/agents"), "{\"model\": \"deepseek-flash\"}")
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("name: must not be blank"));
        send(post("/api/agents"), "{\"name\": \"Research\"}")
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("model: must not be null"));
        send(post("/api/agents"), "{\"name\": \"Research\", \"model\": \"gpt-4o\"}")
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("model: must be deepseek-flash, gemini-3.8-flash, or qwen3.8-flash"));

        verifyNoInteractions(service);
    }

    // Scenario: Out-of-range values are refused (ADR 076: temperature below 2, topP above 0)
    @Test
    void chatOptionsOutOfRangeAreRejected() throws Exception {
        for (String options : new String[]{
                "{\"temperature\": 2, \"topP\": 0, \"messageLength\": 0}",
                "{\"temperature\": -0.1, \"topP\": 1.1, \"messageLength\": 101}"}) {
            String expected = "chatOptions.messageLength: must be between 1 and 100; "
                    + "chatOptions.temperature: must be at least 0 and below 2; "
                    + "chatOptions.topP: must be above 0 and at most 1";
            send(post("/api/agents"), "{\"name\": \"Research\", \"model\": \"deepseek-flash\", \"chatOptions\": %s}".formatted(options))
                    .andExpect(jsonPath("$.code").value(400))
                    .andExpect(jsonPath("$.message").value(expected));
            send(patch("/api/agents/" + ID), "{\"chatOptions\": %s}".formatted(options))
                    .andExpect(jsonPath("$.code").value(400))
                    .andExpect(jsonPath("$.message").value(expected));
        }
        send(patch("/api/agents/" + ID), "{\"chatOptions\": {\"messageLength\": 101}}")
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("chatOptions.messageLength: must be between 1 and 100"));

        verifyNoInteractions(service);
    }

    @Test
    void chatOptionsAtTheBoundariesAreAccepted() throws Exception {
        // Scenario: The boundaries are accepted. Pins the bounds: e.g. topP < 1 would refuse the default 1.0.
        // Each agent is created and updated with the value sent, not a rounded or defaulted one.
        double[][] cases = {{0, 0.01, 1}, {1.99, 1.0, 100}};
        for (double[] values : cases) {
            String options = "{\"temperature\": %s, \"topP\": %s, \"messageLength\": %d}"
                    .formatted(values[0], values[1], (int) values[2]);
            send(post("/api/agents"), "{\"name\": \"Research\", \"model\": \"deepseek-flash\", \"chatOptions\": %s}".formatted(options))
                    .andExpect(jsonPath("$.code").value(200));
            send(patch("/api/agents/" + ID), "{\"chatOptions\": %s}".formatted(options))
                    .andExpect(jsonPath("$.code").value(200));

            verify(service).createAgent(argThat((CreateAgentRequest request) ->
                    sent(request.getChatOptions(), values)));
            verify(service).updateAgent(eq(ID), argThat((UpdateAgentRequest request) ->
                    sent(request.getChatOptions(), values)));
        }
    }

    private static boolean sent(ChatOptionsInput options, double[] values) {
        return options.getTemperature() == values[0] && options.getTopP() == values[1]
                && options.getMessageLength() == (int) values[2];
    }

    @Test
    void allowedToolsMustNotContainNull() throws Exception {
        send(post("/api/agents"), "{\"name\": \"Research\", \"model\": \"deepseek-flash\", \"allowedTools\": [\"emailTool\", null]}")
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("allowedTools[1]: must not be null"));
        send(patch("/api/agents/" + ID), "{\"allowedTools\": [null]}")
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("allowedTools[0]: must not be null"));

        verifyNoInteractions(service);
    }

    /**
     * A name longer than any mode or tool name is refused before the service would echo it into its 400 message
     * and the log; 200 characters, the limit for names (ADR 032).
     */
    @Test
    void ragModeAndToolNamesAreLimitedTo200Characters() throws Exception {
        String tooLong = "X".repeat(201);
        send(post("/api/agents"), "{\"name\": \"Research\", \"model\": \"deepseek-flash\", \"ragMode\": \"%s\"}"
                .formatted(tooLong))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("ragMode: size must be between 0 and 200"));
        send(patch("/api/agents/" + ID), "{\"ragMode\": \"%s\"}".formatted(tooLong))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("ragMode: size must be between 0 and 200"));
        send(post("/api/agents"), "{\"name\": \"Research\", \"model\": \"deepseek-flash\", \"allowedTools\": [\"%s\"]}"
                .formatted(tooLong))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("allowedTools[0]: size must be between 0 and 200"));
        send(patch("/api/agents/" + ID), "{\"allowedTools\": [\"emailTool\", \"%s\"]}".formatted(tooLong))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("allowedTools[1]: size must be between 0 and 200"));
        verifyNoInteractions(service);

        // 200 is still accepted by validation; the service then decides whether the name is known.
        String longest = "X".repeat(200);
        send(patch("/api/agents/" + ID), "{\"ragMode\": \"%s\", \"allowedTools\": [\"%s\"]}".formatted(longest, longest))
                .andExpect(jsonPath("$.code").value(200));
    }

    @Test
    void allowedKbsMustBeUuids() throws Exception {
        send(post("/api/agents"), "{\"name\": \"Research\", \"model\": \"deepseek-flash\", \"allowedKbs\": [\"kb-1\"]}")
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("allowedKbs[0]: invalid value"));
        send(post("/api/agents"), "{\"name\": \"Research\", \"model\": \"deepseek-flash\", \"allowedKbs\": [null]}")
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("allowedKbs[0]: must not be null"));

        verifyNoInteractions(service);
    }

    @Test
    void tooManyListEntriesAreRejectedBeforeDuplicatesAreDropped() throws Exception {
        String kbs = String.join(", ", Collections.nCopies(51, "\"" + ID + "\""));
        send(post("/api/agents"), "{\"name\": \"Research\", \"model\": \"deepseek-flash\", \"allowedKbs\": [%s]}".formatted(kbs))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("allowedKbs: size must be between 0 and 50"));
        String tools = String.join(", ", Collections.nCopies(51, "\"emailTool\""));
        send(patch("/api/agents/" + ID), "{\"allowedTools\": [%s]}".formatted(tools))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("allowedTools: size must be between 0 and 50"));
        // Scenario: Fifty-one packs are too many
        String packs = String.join(", ", Collections.nCopies(51, "\"payment_platform\""));
        send(post("/api/agents"), "{\"name\": \"Research\", \"model\": \"deepseek-flash\", \"allowedToolPacks\": [%s]}".formatted(packs))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("allowedToolPacks: size must be between 0 and 50"));
        send(patch("/api/agents/" + ID), "{\"allowedToolPacks\": [null]}")
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("allowedToolPacks[0]: must not be null"));

        verifyNoInteractions(service);
    }

    @Test
    void updateReturnsTheAgentObject() throws Exception {
        when(service.updateAgent(eq(ID), any())).thenReturn(vo("Renamed"));

        send(patch("/api/agents/" + ID), "{\"name\": \"Renamed\", \"model\": \"gemini-3.8-flash\"}")
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.name").value("Renamed"));

        verify(service).updateAgent(eq(ID), argThat((UpdateAgentRequest request) ->
                request.getName().equals("Renamed") && request.getModel().equals("gemini-3.8-flash")
                        && request.getChatOptions() == null));
    }

    @Test
    void updateRejectsBlankNameAndUnknownModel() throws Exception {
        send(patch("/api/agents/" + ID), "{\"name\": \" \"}")
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("name: must not be blank"));
        send(patch("/api/agents/" + ID), "{\"model\": \"gpt-4o\"}")
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("model: must be deepseek-flash, gemini-3.8-flash, or qwen3.8-flash"));

        verifyNoInteractions(service);
    }

    @Test
    void deleteReturnsNullData() throws Exception {
        mockMvc.perform(delete("/api/agents/" + ID))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").value(nullValue()));

        verify(service).deleteAgent(ID);
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String json) throws Exception {
        return mockMvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isOk());
    }

    private static AgentVO vo(String name) {
        return AgentVO.builder()
                .id(ID.toString())
                .name(name)
                .description(name + " agent")
                .systemPrompt("Be brief.")
                .model("deepseek-flash")
                .ragMode("NAIVE")
                .allowedTools(List.of("dataBaseTool"))
                .allowedKbs(List.of(KB.toString()))
                .chatOptions(ChatOptions.defaults())
                .createdAt(CREATED)
                .updatedAt(CREATED)
                .build();
    }

}
