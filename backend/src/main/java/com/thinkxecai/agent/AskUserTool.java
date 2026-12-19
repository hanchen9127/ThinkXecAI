package com.thinkxecai.agent;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.agent.tool.ToolCallFailure;
import com.thinkxecai.datatool.DataToolArguments;
import com.thinkxecai.datatool.DataToolParameter;
import com.thinkxecai.model.ToolFailureKind;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.DefaultToolDefinition;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.execution.ToolExecutionException;

import java.util.List;

/**
 * {@code ask_user} (ADR 096 §7): an Agentic run asks the user for facts it cannot get. The call only checks its
 * arguments; {@link AgentRuntime} ends the run after the reply's other calls when it succeeded, and saves the question
 * as the run's reply. Offered by Agentic only, so it is not one of the listed tools.
 */
public final class AskUserTool implements ToolCallback {

    public static final String NAME = "ask_user";
    static final String MISSING_FIELDS = "missingFields";
    static final String QUESTION = "question";
    static final String SENT = "Question sent to the user.";

    static final String DESCRIPTION = "Asks the user for facts no tool can give, such as the account or the "
            + "environment. Make the queries you can make first, in the same reply if you like; this call ends the "
            + "run, and the user's answer starts the next one.";

    private static final List<DataToolParameter> PARAMETERS = List.of(
            DataToolParameter.required(MISSING_FIELDS, DataToolParameter.Type.TEXTS,
                    "What is missing: the names of the case conditions, such as accountId, or of other facts."),
            DataToolParameter.required(QUESTION, DataToolParameter.Type.QUERY,
                    "The question to the user, in their language."));

    /** What the user is asked. */
    public record Question(List<String> missingFields, String question) {

        public Question {
            missingFields = List.copyOf(missingFields);
        }
    }

    private final ObjectMapper objectMapper;
    private final ToolDefinition definition;

    public AskUserTool(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        try {
            this.definition = DefaultToolDefinition.builder()
                    .name(NAME)
                    .description(DESCRIPTION)
                    .inputSchema(objectMapper.writeValueAsString(DataToolArguments.schema(PARAMETERS, objectMapper)))
                    .build();
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("ask_user schema could not be written", e);
        }
    }

    /**
     * The question in {@code arguments}, checked as the data tools check theirs, with at least one missing field.
     *
     * @throws ToolCallFailure with {@code INVALID_ARGUMENTS} when they are not valid
     */
    public Question parse(String arguments) {
        DataToolArguments parsed = DataToolArguments.parse(arguments, PARAMETERS, objectMapper);
        List<String> missing = parsed.texts(MISSING_FIELDS);
        if (missing.isEmpty()) {
            throw new ToolCallFailure(ToolFailureKind.INVALID_ARGUMENTS, MISSING_FIELDS + " must not be empty.");
        }
        return new Question(missing, parsed.text(QUESTION));
    }

    @Override
    public ToolDefinition getToolDefinition() {
        return definition;
    }

    /** Checks the arguments; a failure goes to the model as the data tools' failures do (ADR 064). */
    @Override
    public String call(String toolInput) {
        try {
            parse(toolInput);
        } catch (RuntimeException e) {
            throw new ToolExecutionException(definition, e);
        }
        return SENT;
    }

    @Override
    public String call(String toolInput, ToolContext toolContext) {
        return call(toolInput);
    }

}
