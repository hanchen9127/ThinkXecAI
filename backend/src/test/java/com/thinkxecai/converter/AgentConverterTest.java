package com.thinkxecai.converter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.model.ChatOptions;
import com.thinkxecai.model.dto.AgentDTO;
import com.thinkxecai.model.entity.AgentEntity;
import com.thinkxecai.model.request.CreateAgentRequest;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AgentConverterTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final AgentConverter converter = new AgentConverter(JSON);

    @Test
    void jsonFieldsRoundTripBetweenDtoAndEntity() throws Exception {
        AgentDTO dto = AgentDTO.builder()
                .id(UUID.randomUUID())
                .name("Research Agent")
                .description("Answers research questions")
                .systemPrompt("You are a helpful research assistant.")
                .model("deepseek-flash")
                .ragMode("NAIVE")
                .allowedTools(List.of("dataBaseTool"))
                .allowedKbs(List.of(UUID.randomUUID().toString()))
                .chatOptions(ChatOptions.builder().temperature(0.3).topP(0.9).messageLength(5).build())
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();

        AgentEntity entity = converter.toEntity(dto);
        assertThat(JSON.readTree(entity.getAllowedTools())).isEqualTo(JSON.readTree("[\"dataBaseTool\"]"));
        assertThat(JSON.readTree(entity.getChatOptions()))
                .isEqualTo(JSON.readTree("{\"temperature\": 0.3, \"topP\": 0.9, \"messageLength\": 5}"));

        AgentDTO roundTripped = converter.toDTO(entity);
        assertThat(roundTripped.getAllowedTools()).isEqualTo(dto.getAllowedTools());
        assertThat(roundTripped.getAllowedKbs()).isEqualTo(dto.getAllowedKbs());
        assertThat(roundTripped.getChatOptions()).isEqualTo(dto.getChatOptions());
        assertThat(roundTripped.getRagMode()).isEqualTo("NAIVE");
        assertThat(converter.toVO(roundTripped).getRagMode()).isEqualTo("NAIVE");
    }

    @Test
    void absentJsonFieldsStayNullSoTheColumnDefaultsApply() {
        // a JSON null would be stored instead of the column default (ADR 009) and read back as null
        AgentEntity entity = converter.toEntity(AgentDTO.builder().name("a").model("deepseek-flash").build());

        assertThat(entity.getAllowedTools()).isNull();
        assertThat(entity.getAllowedKbs()).isNull();
        assertThat(entity.getChatOptions()).isNull();
        assertThat(entity.getRagMode()).isNull();
    }

    @Test
    void storedChatOptionsFallBackToTheDefaultsWhenBlankOrMissingKeys() {
        ChatOptions defaults = ChatOptions.builder().temperature(0.7).topP(1.0).messageLength(10).build();

        assertThat(converter.toDTO(entityWithChatOptions(null)).getChatOptions()).isEqualTo(defaults);
        assertThat(converter.toDTO(entityWithChatOptions(" ")).getChatOptions()).isEqualTo(defaults);
        assertThat(converter.toDTO(entityWithChatOptions("{\"messageLength\": 30}")).getChatOptions())
                .isEqualTo(ChatOptions.builder().temperature(0.7).topP(1.0).messageLength(30).build());
    }

    private static AgentEntity entityWithChatOptions(String json) {
        return AgentEntity.builder().name("a").model("deepseek-flash").allowedTools("[]").allowedKbs("[]").chatOptions(json).build();
    }

    @Test
    void createRequestAppliesSpecDefaultsWhenOmitted() {
        CreateAgentRequest request = new CreateAgentRequest();
        request.setName("Bare Agent");
        request.setModel("gemini-3.8-flash");

        AgentDTO dto = converter.fromCreateRequest(request);

        assertThat(dto.getAllowedTools()).isEmpty();
        assertThat(dto.getAllowedKbs()).isEmpty();
        assertThat(dto.getChatOptions().getTemperature()).isEqualTo(0.7);
        assertThat(dto.getChatOptions().getTopP()).isEqualTo(1.0);
        assertThat(dto.getChatOptions().getMessageLength()).isEqualTo(10);
        // Left to the column default (ADR 009, 071), not repeated in Java.
        assertThat(dto.getRagMode()).isNull();
    }

}
