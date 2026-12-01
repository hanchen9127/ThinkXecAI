package com.thinkxecai.agent;

import com.thinkxecai.agent.tool.ToolCallFailure;
import com.thinkxecai.model.ToolFailureKind;
import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.execution.ToolExecutionException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** What the model is told when a tool fails (ADR 041); the run's own handling is in {@link AgentRunnerTest}. */
class ToolFailureTest {

    private static final ToolDefinition TOOL = ToolDefinition.builder()
            .name("weather").description("Sample weather.").inputSchema("{\"type\":\"object\"}").build();

    @Test
    void theModelGetsTheToolAndTheFailuresTypeOnly() {
        String text = AgentRuntimeFactory.toolFailed(
                new ToolExecutionException(TOOL, new IllegalStateException("Weather service at 127.0.0.1:8081 refused")));

        assertThat(text).isEqualTo("Tool weather failed: IllegalStateException.");
    }

    @Test
    void aToolsOwnFailureReachesTheModelAsTheToolWroteIt() {
        String text = AgentRuntimeFactory.toolFailed(new ToolExecutionException(TOOL,
                new ToolCallFailure(ToolFailureKind.REFUSED, "Knowledge base x is not available to this agent.")));

        assertThat(text).isEqualTo("Knowledge base x is not available to this agent.");
    }

    @Test
    void anErrorStillEndsTheRun() {
        StackOverflowError error = new StackOverflowError();

        assertThatThrownBy(() -> AgentRuntimeFactory.toolFailed(new ToolExecutionException(TOOL, error))).isSameAs(error);
    }

}
