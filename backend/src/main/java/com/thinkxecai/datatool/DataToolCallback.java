package com.thinkxecai.datatool;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.agent.tool.RunClock;
import com.thinkxecai.agent.tool.ToolCallFailure;
import com.thinkxecai.model.ToolFailureKind;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.DefaultToolDefinition;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.execution.ToolExecutionException;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One {@link DataTool} as the model calls it (ADR 094), the same steps for every pack tool: the arguments are
 * checked against the tool's parameters and an added {@code asOf}; the time is {@code asOf} or the run clock's, and
 * a later {@code asOf} is refused; the tool runs; its records go back as
 * {@code {"asOf": …, "records": […], "truncated": …}}, with {@code "note": "No records"} when there are none; and
 * the call's entry is put in the run's {@link DataToolLog}. A failure reaches the model as a
 * {@link ToolExecutionException}, so the run goes on (ADR 041); a call that did not run its query leaves no entry.
 */
public final class DataToolCallback implements ToolCallback {

    /** The argument every pack tool takes (ADR 094). */
    public static final String AS_OF = "asOf";

    static final String NO_RECORDS = "No records";

    private static final DateTimeFormatter UTC_TIME = DateTimeFormatter.ISO_OFFSET_DATE_TIME;

    private final DataTool tool;
    private final List<DataToolParameter> parameters;
    private final ToolDefinition definition;
    private final ObjectMapper objectMapper;

    DataToolCallback(DataTool tool, ObjectMapper objectMapper) {
        this.tool = tool;
        this.objectMapper = objectMapper;
        List<DataToolParameter> all = new ArrayList<>(tool.parameters());
        all.add(DataToolParameter.optional(AS_OF, DataToolParameter.Type.TIME,
                "The time to see the records at, ISO 8601 with an offset; not after now. Default: now."));
        this.parameters = List.copyOf(all);
        String schema;
        try {
            schema = objectMapper.writeValueAsString(DataToolArguments.schema(parameters, objectMapper));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Schema of " + tool.name() + " cannot be written", e);
        }
        this.definition = DefaultToolDefinition.builder()
                .name(tool.name())
                .description(tool.description())
                .inputSchema(schema)
                .build();
    }

    public DataTool tool() {
        return tool;
    }

    @Override
    public ToolDefinition getToolDefinition() {
        return definition;
    }

    /** A data tool needs the run's clock and log; without a context the call fails, never at the live time. */
    @Override
    public String call(String toolInput) {
        return call(toolInput, null);
    }

    @Override
    public String call(String toolInput, ToolContext toolContext) {
        try {
            return run(toolInput, toolContext);
        } catch (ToolExecutionException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new ToolExecutionException(definition, e);
        }
    }

    private String run(String toolInput, ToolContext toolContext) {
        RunClock runClock = RunClock.from(toolContext);
        DataToolLog log = DataToolLog.from(toolContext);
        DataToolArguments arguments = DataToolArguments.parse(toolInput, parameters, objectMapper);
        OffsetDateTime now = runClock.time().toOffsetDateTime().withOffsetSameInstant(ZoneOffset.UTC);
        OffsetDateTime time = arguments.has(AS_OF) ? arguments.time(AS_OF) : now;
        if (time.isAfter(now)) {
            throw new ToolCallFailure(ToolFailureKind.INVALID_ARGUMENTS,
                    AS_OF + " cannot be after the current time, " + UTC_TIME.format(now) + ".");
        }
        long started = System.nanoTime();
        DataToolResult result = tool.run(arguments, new DataToolCall(time));
        int durationMs = (int) Math.min(Integer.MAX_VALUE, (System.nanoTime() - started) / 1_000_000);

        Map<String, Object> answer = new LinkedHashMap<>();
        answer.put(AS_OF, UTC_TIME.format(time));
        answer.put("records", result.records());
        answer.put("truncated", result.truncated());
        if (result.records().isEmpty()) {
            answer.put("note", NO_RECORDS);
        }
        Map<String, Object> query = new LinkedHashMap<>();
        arguments.values().forEach((name, value) -> query.put(name,
                value instanceof OffsetDateTime given ? UTC_TIME.format(given) : value));
        query.put(AS_OF, UTC_TIME.format(time));
        String json = write(answer);
        log.put(new DataToolLog.Entry(tool.name(), write(query), result.evidenceIds(), result.truncated(), durationMs));
        return json;
    }

    private String write(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("The result of " + tool.name() + " cannot be written as JSON", e);
        }
    }

}
