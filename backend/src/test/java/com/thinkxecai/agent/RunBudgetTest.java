package com.thinkxecai.agent;

import com.thinkxecai.agent.tool.ToolCallFailure;
import com.thinkxecai.model.ToolFailureKind;
import com.thinkxecai.rag.mode.RunLimits;
import java.util.Iterator;
import java.util.List;
import java.util.function.Supplier;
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

    // Scenario: A call that broke is made again
    @Test
    void aCallThatBrokeMayBeMadeAgainAndEachTryCounts() {
        RunBudget budget = new RunBudget(new RunLimits(12, 5));
        ToolCallback search = guarded(budget, new ToolCallFailure(ToolFailureKind.TOOL_ERROR, "No answer."),
                new IllegalStateException("bug"));

        assertThatThrownBy(() -> search.call("{\"query\":\"retry\"}")).cause().hasMessage("No answer.");
        assertThatThrownBy(() -> search.call("{\"query\":\"retry\"}")).cause().hasMessage("bug");
        assertThat(search.call("{\"query\":\"retry\"}")).isEqualTo("ran");
        assertThat(budget.toolCalls()).isEqualTo(3);

        assertThatThrownBy(() -> search.call("{\"query\":\"retry\"}")).cause().hasMessage(RunBudget.REPEATED);
    }

    @Test
    void anExceptionSpringAiDidNotWrapIsABrokenCallToo() {
        RunBudget budget = new RunBudget(new RunLimits(12, 5));
        Iterator<RuntimeException> failures = List.<RuntimeException>of(new IllegalStateException("bug")).iterator();
        ToolCallback search = budget.guard(List.of(tool("search", () -> {
            if (failures.hasNext()) {
                throw failures.next();
            }
            return "ran";
        }))).get(0);

        assertThatThrownBy(() -> search.call("{}")).isInstanceOf(IllegalStateException.class);
        assertThat(search.call("{}")).isEqualTo("ran");
    }

    // Scenarios: A failure that is not a broken tool; An email that may have been sent
    @Test
    void aCallThatWasWrongRefusedOrMayHaveHappenedIsNotMadeAgain() {
        for (ToolCallFailure failure : List.of(
                new ToolCallFailure(ToolFailureKind.INVALID_ARGUMENTS, "Wrong."),
                new ToolCallFailure(ToolFailureKind.REFUSED, "Not allowed."),
                ToolCallFailure.outcomeUnknown("Maybe sent."))) {
            ToolCallback send = guarded(new RunBudget(new RunLimits(12, 5)), failure);

            assertThatThrownBy(() -> send.call("{}")).cause().isSameAs(failure);
            assertThatThrownBy(() -> send.call("{}")).as(failure.getMessage()).cause().hasMessage(RunBudget.REPEATED);
        }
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

    /** A tool that fails with each of these in turn, wrapped as Spring AI does, and then works. */
    private static ToolCallback guarded(RunBudget budget, RuntimeException... failures) {
        Iterator<RuntimeException> next = List.of(failures).iterator();
        ToolDefinition definition = echo("search").getToolDefinition();
        return budget.guard(List.of(tool("search", () -> {
            if (next.hasNext()) {
                throw new ToolExecutionException(definition, next.next());
            }
            return "ran";
        }))).get(0);
    }

    private static ToolCallback echo(String name) {
        return tool(name, () -> "ran");
    }

    private static ToolCallback tool(String name, Supplier<String> result) {
        ToolDefinition definition = ToolDefinition.builder().name(name).description(name).inputSchema("{}").build();
        return new ToolCallback() {
            @Override
            public ToolDefinition getToolDefinition() {
                return definition;
            }

            @Override
            public String call(String toolInput) {
                return result.get();
            }
        };
    }

}
