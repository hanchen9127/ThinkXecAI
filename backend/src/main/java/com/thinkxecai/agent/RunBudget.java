package com.thinkxecai.agent;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.thinkxecai.agent.tool.ToolCallFailure;
import com.thinkxecai.model.ToolFailureKind;
import com.thinkxecai.rag.mode.RunLimits;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.execution.ToolExecutionException;
import org.springframework.ai.tool.metadata.ToolMetadata;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * One run's model calls and tool calls against its mode's limits (ADR 095). The run's tool callbacks are wrapped so a
 * call is refused, as {@code REFUSED}, before it reaches its tool: when it repeats an earlier call of the run (same
 * tool, same arguments after normalising), which still counts, or when the tool calls are used up, which does not.
 * A call that broke ({@code TOOL_ERROR}) may be made again, unless its action may have happened all the same.
 * The runtime asks {@link #toolsWithdrawn()} before each model call. One instance belongs to one run.
 */
final class RunBudget {

    /** The run's budget in the tool context, so a call to a tool the run lacks is counted too. */
    static final String CONTEXT_KEY = "thinkxecai.runBudget";

    static final String REPEATED = "This call repeats an earlier call in this run. Use that call's result.";

    /** Ends the system message of a call made without tools. */
    static final String ANSWER_NOW = "You can make no more tool calls in this run. Answer now from what you have "
            + "found, and say what is still unconfirmed.";

    private static final ObjectMapper JSON = new ObjectMapper();

    private final RunLimits limits;
    private final Set<String> seen = new HashSet<>();
    private int modelCalls;
    private int toolCalls;

    RunBudget(RunLimits limits) {
        this.limits = limits;
    }

    static String usedUp(int maxToolCalls) {
        return "This run has used its " + maxToolCalls + " tool calls. Answer from what you have.";
    }

    int maxModelCalls() {
        return limits.maxModelCalls();
    }

    int modelCalls() {
        return modelCalls;
    }

    int toolCalls() {
        return toolCalls;
    }

    /** Whether the next model call gets no tools: it is the last allowed, or the tool calls are used up. */
    boolean toolsWithdrawn() {
        return modelCalls >= limits.maxModelCalls() - 1 || toolCalls >= limits.maxToolCalls();
    }

    /** Whether no model call is left. */
    boolean modelCallsUsedUp() {
        return modelCalls >= limits.maxModelCalls();
    }

    void modelCallMade() {
        modelCalls++;
    }

    /**
     * Counts a call to a tool the run does not have, answered as {@code UNKNOWN_TOOL}: like any failed call it uses
     * one of the tool calls, unless they are used up.
     */
    void unknownToolCalled() {
        if (toolCalls < limits.maxToolCalls()) {
            toolCalls++;
        }
    }

    /** The callbacks, each asking this budget before it runs. */
    List<ToolCallback> guard(List<ToolCallback> callbacks) {
        return callbacks.stream().<ToolCallback>map(Guarded::new).toList();
    }

    /** Counts the call, or refuses it with the text the model gets. */
    private void admit(String call) {
        if (toolCalls >= limits.maxToolCalls()) {
            throw new ToolCallFailure(ToolFailureKind.REFUSED, usedUp(limits.maxToolCalls()));
        }
        toolCalls++;
        if (!seen.add(call)) {
            throw new ToolCallFailure(ToolFailureKind.REFUSED, REPEATED);
        }
    }

    /** Whether a call that threw this may be made again with the same arguments. */
    private static boolean mayRepeat(Throwable thrown) {
        Throwable cause = thrown instanceof ToolExecutionException wrapper ? ToolOutcomes.thrownBy(wrapper) : thrown;
        return ToolOutcomes.kindOf(cause) == ToolFailureKind.TOOL_ERROR
                && !(cause instanceof ToolCallFailure failure && failure.isOutcomeUnknown());
    }

    /**
     * The arguments as canonical JSON: object keys in order, null fields dropped, text trimmed. Arguments that are not
     * JSON are their trimmed text.
     */
    static String normalised(String toolInput) {
        String text = toolInput == null ? "" : toolInput.strip();
        if (text.isEmpty()) {
            return "{}";
        }
        try {
            return JSON.writeValueAsString(canonical(JSON.readTree(text)));
        } catch (JsonProcessingException e) {
            return text;
        }
    }

    private static JsonNode canonical(JsonNode node) {
        if (node.isObject()) {
            Map<String, JsonNode> sorted = new TreeMap<>();
            for (Map.Entry<String, JsonNode> field : node.properties()) {
                if (!field.getValue().isNull()) {
                    sorted.put(field.getKey(), canonical(field.getValue()));
                }
            }
            ObjectNode object = JsonNodeFactory.instance.objectNode();
            sorted.forEach(object::set);
            return object;
        }
        if (node.isArray()) {
            List<JsonNode> items = new ArrayList<>();
            node.forEach(item -> items.add(canonical(item)));
            ArrayNode array = JsonNodeFactory.instance.arrayNode();
            items.forEach(array::add);
            return array;
        }
        if (node.isTextual()) {
            return JsonNodeFactory.instance.textNode(node.textValue().strip());
        }
        return node;
    }

    private final class Guarded implements ToolCallback {

        private final ToolCallback delegate;

        private Guarded(ToolCallback delegate) {
            this.delegate = delegate;
        }

        @Override
        public ToolDefinition getToolDefinition() {
            return delegate.getToolDefinition();
        }

        @Override
        public ToolMetadata getToolMetadata() {
            return delegate.getToolMetadata();
        }

        @Override
        public String call(String toolInput) {
            return call(toolInput, null);
        }

        @Override
        public String call(String toolInput, ToolContext toolContext) {
            String call = getToolDefinition().name() + '\u0000' + normalised(toolInput);
            try {
                admit(call);
            } catch (ToolCallFailure refused) {
                throw new ToolExecutionException(getToolDefinition(), refused);
            }
            try {
                return toolContext == null ? delegate.call(toolInput) : delegate.call(toolInput, toolContext);
            } catch (RuntimeException | Error e) {
                if (mayRepeat(e)) {
                    seen.remove(call);
                }
                throw e;
            }
        }
    }

}
