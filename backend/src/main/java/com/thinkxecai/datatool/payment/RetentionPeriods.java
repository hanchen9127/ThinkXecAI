package com.thinkxecai.datatool.payment;

import com.thinkxecai.agent.tool.ToolCallFailure;
import com.thinkxecai.model.ToolFailureKind;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * How long each plan keeps its runtime logs (ADR 094 §4), from {@code THINKXECAI_DATA_TOOLS_RETENTION}: comma-separated
 * {@code plan=<days>d} pairs, for example {@code basic=7d,pro=30d}. Plan names are matched without regard to case. An
 * empty setting is allowed, and then every runtime lookup fails naming the setting; a malformed one stops startup.
 */
@Component
public class RetentionPeriods {

    /** The environment variable, named in every error. */
    public static final String SETTING = "THINKXECAI_DATA_TOOLS_RETENTION";

    private static final Pattern PAIR = Pattern.compile("([^=\\s,]+)\\s*=\\s*([1-9][0-9]{0,4})d");

    private final Map<String, Duration> periods;

    public RetentionPeriods(@Value("${thinkxecai.data-tools.retention:}") String setting) {
        this.periods = parse(setting);
    }

    /**
     * The retention of {@code plan}.
     *
     * @throws ToolCallFailure {@code TOOL_ERROR} naming the plan and the setting when it has no entry
     */
    public Duration of(String plan) {
        Duration period = periods.get(plan.toLowerCase(Locale.ROOT));
        if (period == null) {
            throw new ToolCallFailure(ToolFailureKind.TOOL_ERROR, "The runtime log retention of plan " + plan
                    + " is not set: add it to " + SETTING + ", for example " + plan.toLowerCase(Locale.ROOT) + "=30d.");
        }
        return period;
    }

    static Map<String, Duration> parse(String setting) {
        Map<String, Duration> parsed = new LinkedHashMap<>();
        if (setting == null || setting.isBlank()) {
            return Map.of();
        }
        for (String part : setting.split(",", -1)) {
            Matcher matcher = PAIR.matcher(part.strip());
            if (!matcher.matches()) {
                throw new IllegalStateException(SETTING + " must be plan=<days>d pairs separated by commas, for example"
                        + " basic=7d,pro=30d; this part is not: \"" + part.strip() + "\"");
            }
            String plan = matcher.group(1).toLowerCase(Locale.ROOT);
            if (parsed.put(plan, Duration.ofDays(Integer.parseInt(matcher.group(2)))) != null) {
                throw new IllegalStateException(SETTING + " names plan " + plan + " twice");
            }
        }
        return Map.copyOf(parsed);
    }

}
