package com.thinkxecai.converter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.model.ChatMessageMetadata;
import com.thinkxecai.model.ChatMessageRole;
import com.thinkxecai.model.TokenUsage;
import com.thinkxecai.model.ToolCallMetadata;
import com.thinkxecai.model.ToolFailureKind;
import com.thinkxecai.model.ToolResponseMetadata;
import com.thinkxecai.model.dto.ChatMessageDTO;
import com.thinkxecai.model.entity.ChatMessageEntity;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ChatMessageConverterTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ChatMessageConverter converter = new ChatMessageConverter(objectMapper);

    @Test
    void assistantToolCallsRoundTripBetweenDtoAndEntity() {
        ChatMessageMetadata metadata = new ChatMessageMetadata(List.of(
                new ToolCallMetadata("call-1", "function", "getDate", "{}"),
                new ToolCallMetadata("call-2", "function", "KnowledgeTool", "{\"kbsId\":\"kb-1\",\"query\":\"refund\"}")
        ), null);
        ChatMessageDTO dto = message(ChatMessageRole.ASSISTANT, "", metadata);

        ChatMessageEntity entity = converter.toEntity(dto);
        assertThat(entity.getRole()).isEqualTo("assistant");

        ChatMessageDTO roundTripped = converter.toDTO(entity);
        assertThat(roundTripped.getMetadata()).isEqualTo(metadata);
        assertThat(roundTripped.getRole()).isEqualTo(ChatMessageRole.ASSISTANT);
    }

    @Test
    void toolResponseRoundTripsBetweenDtoAndEntityWithItsFailure() {
        ChatMessageMetadata metadata = new ChatMessageMetadata(null,
                new ToolResponseMetadata("call-1", "getDate", "2026-10-03", ToolFailureKind.REFUSED));
        ChatMessageDTO dto = message(ChatMessageRole.TOOL, "2026-10-03", metadata);

        ChatMessageEntity entity = converter.toEntity(dto);
        assertThat(entity.getRole()).isEqualTo("tool");

        ChatMessageDTO roundTripped = converter.toDTO(entity);
        assertThat(roundTripped.getMetadata()).isEqualTo(metadata);
        assertThat(roundTripped.getRole()).isEqualTo(ChatMessageRole.TOOL);
    }

    @Test
    void storedJsonUsesTheSpecShapeAndOmitsAbsentParts() throws Exception {
        ChatMessageDTO assistant = message(ChatMessageRole.ASSISTANT, "", new ChatMessageMetadata(
                List.of(new ToolCallMetadata("call-1", "function", "getDate", "{}")), null));
        ChatMessageDTO tool = message(ChatMessageRole.TOOL, "2026-10-03", new ChatMessageMetadata(
                null, new ToolResponseMetadata("call-1", "getDate", "2026-10-03", null)));

        JsonNode assistantJson = objectMapper.readTree(converter.toEntity(assistant).getMetadata());
        assertThat(fieldNames(assistantJson)).containsExactly("toolCalls");
        assertThat(fieldNames(assistantJson.get("toolCalls").get(0)))
                .containsExactlyInAnyOrder("id", "type", "name", "arguments");

        JsonNode toolJson = objectMapper.readTree(converter.toEntity(tool).getMetadata());
        assertThat(fieldNames(toolJson)).containsExactly("toolResponse");
        assertThat(fieldNames(toolJson.get("toolResponse")))
                .containsExactlyInAnyOrder("id", "name", "responseData", "failure");
        assertThat(toolJson.get("toolResponse").get("failure").isNull()).isTrue();
    }

    @Test
    void unknownJsonKeysAreIgnoredAndAMissingFailureIsNone() {
        ChatMessageEntity entity = entity("tool",
                "{\"toolResponse\":{\"id\":\"call-1\",\"name\":\"getDate\",\"responseData\":\"x\",\"extra\":1},\"legacy\":true}");

        ChatMessageDTO dto = converter.toDTO(entity);

        assertThat(dto.getMetadata().toolResponse()).isEqualTo(new ToolResponseMetadata("call-1", "getDate", "x", null));
        assertThat(dto.getMetadata().toolCalls()).isNull();
    }

    @Test
    void usageRoundTripsBesideToolCallsAndAlone() throws Exception {
        ChatMessageMetadata withCalls = new ChatMessageMetadata(
                List.of(new ToolCallMetadata("call-1", "function", "getDate", "{}")), null, new TokenUsage(120, 30, 150));
        ChatMessageMetadata alone = new ChatMessageMetadata(null, null, new TokenUsage(200, 10, 210));

        for (ChatMessageMetadata metadata : List.of(withCalls, alone)) {
            ChatMessageDTO roundTripped = converter.toDTO(converter.toEntity(message(ChatMessageRole.ASSISTANT, "", metadata)));
            assertThat(roundTripped.getMetadata()).isEqualTo(metadata);
        }
        JsonNode json = objectMapper.readTree(converter.toEntity(message(ChatMessageRole.ASSISTANT, "Done.", alone)).getMetadata());
        assertThat(fieldNames(json)).containsExactly("usage");
        assertThat(fieldNames(json.get("usage"))).containsExactlyInAnyOrder("promptTokens", "completionTokens", "totalTokens");
    }

    @Test
    void metadataStoredBeforeUsageReadsItAsNone() {
        ChatMessageDTO dto = converter.toDTO(entity("assistant",
                "{\"toolCalls\":[{\"id\":\"call-1\",\"type\":\"function\",\"name\":\"getDate\",\"arguments\":\"{}\"}]}"));

        assertThat(dto.getMetadata().usage()).isNull();
        assertThat(dto.getMetadata().toolCalls()).hasSize(1);
    }

    @Test
    void nullMetadataRoundTripsToNull() {
        ChatMessageDTO dto = converter.toDTO(entity("user", null));
        assertThat(dto.getMetadata()).isNull();

        ChatMessageEntity roundTripped = converter.toEntity(dto);
        assertThat(roundTripped.getMetadata()).isNull();
    }

    private static ChatMessageDTO message(ChatMessageRole role, String content, ChatMessageMetadata metadata) {
        return ChatMessageDTO.builder()
                .id(UUID.randomUUID())
                .sessionId(UUID.randomUUID())
                .role(role)
                .content(content)
                .metadata(metadata)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();
    }

    private static ChatMessageEntity entity(String role, String metadataJson) {
        return ChatMessageEntity.builder()
                .id(UUID.randomUUID())
                .sessionId(UUID.randomUUID())
                .role(role)
                .content("content")
                .metadata(metadataJson)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();
    }

    private static List<String> fieldNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

}
