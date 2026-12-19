package com.thinkxecai.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.agent.tool.ToolCallFailure;
import com.thinkxecai.model.ToolFailureKind;
import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.execution.ToolExecutionException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Scenarios of "ask_user asks the user" (case-conditions spec): the tool's arguments. */
class AskUserToolTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AskUserTool tool = new AskUserTool(objectMapper);

    // Scenario: The question and what is missing
    @Test
    void itReadsTheMissingFieldsAndTheQuestionTrimmed() {
        AskUserTool.Question question = tool.parse(
                "{\"missingFields\": [\" environment \", \"symptom\"], \"question\": \" Which environment? \"}");

        assertThat(question.missingFields()).containsExactly("environment", "symptom");
        assertThat(question.question()).isEqualTo("Which environment?");
        assertThat(tool.call("{\"missingFields\": [\"environment\"], \"question\": \"Which?\"}"))
                .isEqualTo(AskUserTool.SENT);
    }

    // Scenario: ask_user without missing fields is invalid
    @Test
    void noMissingFieldOrNoQuestionIsInvalidAndReachesTheModelAsAToolFailure() {
        assertThatThrownBy(() -> tool.parse("{\"missingFields\": [], \"question\": \"Which?\"}"))
                .isInstanceOfSatisfying(ToolCallFailure.class,
                        failure -> assertThat(failure.kind()).isEqualTo(ToolFailureKind.INVALID_ARGUMENTS));
        assertThatThrownBy(() -> tool.call("{\"missingFields\": [\"environment\"]}"))
                .isInstanceOf(ToolExecutionException.class).cause().isInstanceOfSatisfying(ToolCallFailure.class,
                        failure -> assertThat(failure.kind()).isEqualTo(ToolFailureKind.INVALID_ARGUMENTS));
    }

    @Test
    void itsSchemaRequiresBoth() throws Exception {
        JsonNode schema = objectMapper.readTree(tool.getToolDefinition().inputSchema());

        assertThat(tool.getToolDefinition().name()).isEqualTo("ask_user");
        assertThat(schema.get("required").toString()).isEqualTo("[\"missingFields\",\"question\"]");
    }

}
