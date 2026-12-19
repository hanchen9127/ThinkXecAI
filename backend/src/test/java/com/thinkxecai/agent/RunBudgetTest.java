package com.thinkxecai.agent;

import com.thinkxecai.agent.tool.ToolCallFailure;
import com.thinkxecai.model.ToolFailureKind;
import com.thinkxecai.rag.mode.RunLimits;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.execution.ToolExecutionException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** How a run's budget compares calls and when it withdraws the tools (ADR 095). */
class RunBudgetTest {

    @Test
    void argumentsAreComparedWithKeysInOrderNullsDroppedAndTextTrimmed() {
        assertThat(RunBudget.normalised("{\"b\": \" x \", \"a\": null, \"c\": {\"z\": 1, \"y\": [\" p \", null]}}"))
                .isEqualTo("{\"b\":\"x\",\"c\":{\"y\":[\"p\",null],\"z\":1}}");
        assertThat(RunBudget.normalised("{\"query\": \"retry\"}"))
                .isEqualTo(RunBudget.normalised(" {\"docTypes\": null, \"query\": \" retry \"} "));
        assertThat(RunBudget.normalised("{\"query\": \"retry\"}"))
                .isNotEqualTo(RunBudget.normalised("{\"query\": \"retry\", \"docTypes\": []}"));
    }

    @Test
    void argumentsThatAreNotJsonAreTheirTrimmedText() {
        assertThat(RunBudget.normalised("  not json ")).isEqualTo("not json");
        assertThat(RunBudget.normalised("")).isEqualTo("{}");
        assertThat(RunBudget.normalised(null)).isEqualTo("{}");
    }

    @Test
    void theToolsAreWithdrawnForTheLastModelCallOrOnceTheToolCallsAreUsed() {
        RunBudget budget = new RunBudget(new RunLimits(3, 30));

        assertThat(budget.toolsWithdrawn()).isFalse();
        budget.modelCallMade();
        assertThat(budget.toolsWithdrawn()).isFalse();
        budget.modelCallMade();
        assertThat(budget.toolsWithdrawn()).isTrue();
        assertThat(budget.modelCallsUsedUp()).isFalse();
        budget.modelCallMade();
        assertThat(budget.modelCallsUsedUp()).isTrue();
    }

    @Test
    void aRefusedRepeatStillUsesOneOfTheToolCalls() {
        RunBudget budget = new RunBudget(new RunLimits(12, 2));
        ToolCallback search = budget.guard(List.of(echo("search"))).get(0);

        assertThat(search.call("{\"query\":\"retry\"}")).isEqualTo("ran");
        assertThatThrownBy(() -> search.call("{\"query\":\" retry \"}"))
                .isInstanceOf(ToolExecutionException.class)
                .cause()
                .isInstanceOfSatisfying(ToolCallFailure.class, failure -> {
                    assertThat(failure.kind()).isEqualTo(ToolFailureKind.REFUSED);
                    assertThat(failure.getMessage()).isEqualTo(RunBudget.REPEATED);
                });

        assertThat(budget.toolsWithdrawn()).isTrue();
        assertThatThrownBy(() -> search.call("{\"query\":\"delay\"}"))
                .cause()
                .hasMessage(RunBudget.usedUp(2));
    }

    @Test
    void theCountsStopAtTheLimitsAndAnUnknownToolUsesOneCall() {
        RunBudget budget = new RunBudget(new RunLimits(2, 2));
        ToolCallback search = budget.guard(List.of(echo("search"))).get(0);

        budget.modelCallMade();
        assertThat(budget.modelCalls()).isEqualTo(1);
        budget.unknownToolCalled();
        assertThat(budget.toolCalls()).isEqualTo(1);
        assertThat(search.call("{\"query\":\"retry\"}")).isEqualTo("ran");
        assertThat(budget.toolCalls()).isEqualTo(2);

        assertThatThrownBy(() -> search.call("{\"query\":\"delay\"}")).cause().hasMessage(RunBudget.usedUp(2));
        budget.unknownToolCalled();
        assertThat(budget.toolCalls()).as("a call past the limit is not counted").isEqualTo(2);
    }

    private static ToolCallback echo(String name) {
        ToolDefinition definition = ToolDefinition.builder().name(name).description(name).inputSchema("{}").build();
        return new ToolCallback() {
            @Override
            public ToolDefinition getToolDefinition() {
                return definition;
            }

            @Override
            public String call(String toolInput) {
                return "ran";
            }
        };
    }

}
