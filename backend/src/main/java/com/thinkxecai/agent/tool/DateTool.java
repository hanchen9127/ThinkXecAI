package com.thinkxecai.agent.tool;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.stereotype.Component;

import java.time.format.DateTimeFormatter;

/**
 * Answers the run's date (ADR 073): the date of the run clock the runtime passes in the tool context, never the
 * machine's clock read at call time, so every call in a run, and the time stated in the instructions, agree.
 */
@Component
public class DateTool implements Tool {

    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    @Override
    public String getName() {
        return "dateTool";
    }

    @Override
    public String getLabel() {
        return "Date";
    }

    @Override
    public String getDescription() {
        return "Returns the run's date.";
    }

    @Override
    public ToolType getType() {
        return ToolType.FIXED;
    }

    /** Spring AI leaves the {@link ToolContext} parameter out of the schema, so the model passes no arguments. */
    @org.springframework.ai.tool.annotation.Tool(name = "getDate",
            description = "Get the date of this run, formatted as yyyy-MM-dd.")
    public String getDate(ToolContext toolContext) {
        return RunClock.from(toolContext).date().format(FORMAT);
    }

}
