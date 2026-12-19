package com.thinkxecai.conditions;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.agent.tool.RunClock;
import com.thinkxecai.datatool.ConditionField;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

/** Scenarios of "Each Agentic run reads its message first" (case-conditions spec): the extraction call itself. */
class ConditionExtractorTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ConditionExtractor extractor = new ConditionExtractor(objectMapper);
    private final ConditionFields fields = ConditionFields.forAgent(ConditionFieldsTest.PACK);
    private final RunClock clock = RunClock.fixed(Instant.parse("2026-03-10T08:00:00Z"), ZoneOffset.UTC);
    private final List<Prompt> sent = new ArrayList<>();

    // Scenario: The values a message gives are read
    @Test
    void aReplyInACodeFenceIsReadAndChecked() {
        Optional<ConditionFields.Extracted> read = extract(prompt -> "```json\n{\"environment\": \"sandbox\", "
                + "\"paymentId\": [\"pay_1\"], \"region\": \"eu\"}\n```");

        assertThat(read).get().satisfies(extracted -> {
            assertThat(extracted.values()).containsExactly(Map.entry("environment", "sandbox"));
            assertThat(extracted.ids()).containsOnlyKeys("paymentId");
            assertThat(extracted.dropped()).containsExactly("region");
        });
    }

    // Scenario: A failed extraction
    @Test
    void aReplyThatIsNotOneObjectOrAFailedCallGivesNothing() {
        assertThat(extract(prompt -> "[{\"environment\": \"sandbox\"}]")).isEmpty();
        assertThat(extract(prompt -> "The environment is sandbox.")).isEmpty();
        assertThat(extract(prompt -> null)).isEmpty();
        assertThat(extract(prompt -> {
            throw new IllegalStateException("down");
        })).isEmpty();
    }

    // Scenario: The extraction call sees the fields, the current conditions, the time and the message only
    @Test
    void theCallHasTheInstructionsNoToolsAndOneInputWithTheCurrentConditions() throws Exception {
        CaseConditions current = CaseConditions.replay(List.of(
                ConditionChange.set("environment", ConditionField.Kind.SCOPE, "sandbox", null),
                ConditionChange.set("paymentId", ConditionField.Kind.ID, "pay_1", null)));

        extractor.extract(client(prompt -> "{}"), ToolCallingChatOptions.builder().build(), fields, current, clock,
                "Now production.");

        Prompt prompt = sent.get(0);
        assertThat(prompt.getInstructions()).hasSize(2);
        assertThat(prompt.getInstructions().get(0)).isInstanceOf(SystemMessage.class)
                .extracting(message -> message.getText()).isEqualTo(ConditionExtractor.INSTRUCTIONS);
        assertThat(((ToolCallingChatOptions) prompt.getOptions()).getToolCallbacks()).isEmpty();
        JsonNode input = objectMapper.readTree(prompt.getInstructions().get(1).getText());
        assertThat(input.get("fields").size()).isEqualTo(5);
        assertThat(input.at("/fields/1/allowedValues/1").asText()).isEqualTo("production");
        assertThat(input.at("/fields/3/kind").asText()).isEqualTo("plain value");
        assertThat(input.at("/currentConditions/environment").asText()).isEqualTo("sandbox");
        assertThat(input.at("/currentConditions/paymentId/0").asText()).isEqualTo("pay_1");
        assertThat(input.get("currentTime").asText()).isEqualTo("2026-03-10T08:00:00Z");
        assertThat(input.get("message").asText()).isEqualTo("Now production.");
    }

    private Optional<ConditionFields.Extracted> extract(Function<Prompt, String> reply) {
        return extractor.extract(client(reply), ToolCallingChatOptions.builder().build(), fields,
                CaseConditions.none(), clock, "message");
    }

    private ChatClient client(Function<Prompt, String> reply) {
        ChatModel model = new ChatModel() {
            @Override
            public ChatResponse call(Prompt prompt) {
                sent.add(prompt);
                return new ChatResponse(List.of(new Generation(
                        AssistantMessage.builder().content(reply.apply(prompt)).build())));
            }
        };
        return ChatClient.builder(model).build();
    }

}
