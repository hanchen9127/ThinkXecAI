package com.thinkxecai.datatool;

import java.util.List;

/**
 * One typed operation of a {@link DataToolPack} (ADR 094). It declares its arguments and runs its query;
 * {@link DataToolCallback} does everything else once for every tool: the schema the model sees, checking the
 * arguments, the time, the result's JSON, and the log entry.
 */
public interface DataTool {

    /** The name the model calls: lower case, digits and underscores, unique among every tool. */
    String name();

    /** The group the tool belongs to, for example {@code "query_payments"}; counted by the evaluation. */
    String group();

    /** What the model reads to choose the tool, in English; not blank. */
    String description();

    /** The tool's own arguments; {@code asOf} is added to every tool and must not be declared. */
    List<DataToolParameter> parameters();

    /**
     * Runs the query with arguments already checked against {@link #parameters()}.
     *
     * @throws com.thinkxecai.agent.tool.ToolCallFailure when the call cannot be answered, told to the model
     */
    DataToolResult run(DataToolArguments arguments, DataToolCall call);

}
