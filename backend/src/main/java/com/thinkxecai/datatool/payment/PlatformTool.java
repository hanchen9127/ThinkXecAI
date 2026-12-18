package com.thinkxecai.datatool.payment;

import com.thinkxecai.agent.tool.ToolCallFailure;
import com.thinkxecai.datatool.DataTool;
import com.thinkxecai.datatool.DataToolArguments;
import com.thinkxecai.datatool.DataToolCall;
import com.thinkxecai.datatool.DataToolParameter;
import com.thinkxecai.datatool.DataToolResult;
import com.thinkxecai.model.ToolFailureKind;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

/**
 * One tool of the payment platform pack: its name, group, description and parameters, and the query it runs. Every
 * tool but {@code get_service_status} takes {@code accountId} and {@code environment} first (ADR 094 §2).
 */
final class PlatformTool implements DataTool {

    static final String ACCOUNT = "accountId";
    static final String ENVIRONMENT = "environment";
    static final String FROM = "from";
    static final String TO = "to";
    static final List<String> ENVIRONMENTS = List.of("sandbox", "production");

    static final DataToolParameter ACCOUNT_PARAMETER =
            DataToolParameter.required(ACCOUNT, DataToolParameter.Type.ID, "The account, for example acct_123.");
    static final DataToolParameter ENVIRONMENT_PARAMETER =
            DataToolParameter.requiredEnum(ENVIRONMENT, ENVIRONMENTS, "The account's environment.");
    static final DataToolParameter FROM_PARAMETER = DataToolParameter.optional(FROM, DataToolParameter.Type.TIME,
            "The window's start; by default 24 hours before its end.");
    static final DataToolParameter TO_PARAMETER = DataToolParameter.optional(TO, DataToolParameter.Type.TIME,
            "The window's end, no later than the tool's time; by default the tool's time.");

    private static final Duration DEFAULT_WINDOW = Duration.ofHours(24);
    private static final DateTimeFormatter UTC_TIME = DateTimeFormatter.ISO_OFFSET_DATE_TIME;

    /** The query of a tool, given its arguments, the time it reads at, and the run clock's time. */
    @FunctionalInterface
    interface Query {
        DataToolResult run(DataToolArguments arguments, OffsetDateTime time, OffsetDateTime now);
    }

    private final String name;
    private final String group;
    private final String description;
    private final List<DataToolParameter> parameters;
    private final Query query;

    private PlatformTool(String name, String group, String description, List<DataToolParameter> parameters,
                         Query query) {
        this.name = name;
        this.group = group;
        this.description = description;
        this.parameters = List.copyOf(parameters);
        this.query = query;
    }

    /** A tool of one account and environment, which take the first two parameters. */
    static PlatformTool scoped(String name, String group, String description, List<DataToolParameter> parameters,
                               Query query) {
        List<DataToolParameter> all = new ArrayList<>();
        all.add(ACCOUNT_PARAMETER);
        all.add(ENVIRONMENT_PARAMETER);
        all.addAll(parameters);
        return new PlatformTool(name, group, description, all, query);
    }

    /** A tool that is not about one account. */
    static PlatformTool unscoped(String name, String group, String description, List<DataToolParameter> parameters,
                                 Query query) {
        return new PlatformTool(name, group, description, parameters, query);
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public String group() {
        return group;
    }

    @Override
    public String description() {
        return description;
    }

    @Override
    public List<DataToolParameter> parameters() {
        return parameters;
    }

    @Override
    public DataToolResult run(DataToolArguments arguments, DataToolCall call) {
        return query.run(arguments, call.time().withOffsetSameInstant(ZoneOffset.UTC),
                call.now().withOffsetSameInstant(ZoneOffset.UTC));
    }

    /** {@code :a}, {@code :e} and {@code :t}, and {@code :lim} for a list. */
    static MapSqlParameterSource scope(DataToolArguments arguments, OffsetDateTime time) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        PlatformDatabase.text(params, "a", arguments.text(ACCOUNT));
        PlatformDatabase.text(params, "e", arguments.text(ENVIRONMENT));
        PlatformDatabase.time(params, "t", time);
        params.addValue("lim", PlatformDatabase.FETCH);
        return params;
    }

    /** An optional text argument bound as {@code param}, null when not given. */
    static void optionalText(MapSqlParameterSource params, String param, DataToolArguments arguments, String name) {
        PlatformDatabase.text(params, param, arguments.has(name) ? arguments.text(name) : null);
    }

    /**
     * Binds {@code :from} and {@code :to}: {@code to} by default the tool's time and never later, {@code from} by
     * default 24 hours before {@code to} and always before it.
     */
    static void window(MapSqlParameterSource params, DataToolArguments arguments, OffsetDateTime time) {
        OffsetDateTime to = arguments.has(TO) ? arguments.time(TO) : time;
        if (to.isAfter(time)) {
            throw new ToolCallFailure(ToolFailureKind.INVALID_ARGUMENTS,
                    TO + " cannot be after the tool's time, " + UTC_TIME.format(time) + ".");
        }
        OffsetDateTime from = arguments.has(FROM) ? arguments.time(FROM) : to.minus(DEFAULT_WINDOW);
        if (!from.isBefore(to)) {
            throw new ToolCallFailure(ToolFailureKind.INVALID_ARGUMENTS,
                    FROM + " must be before " + TO + ", " + UTC_TIME.format(to) + ".");
        }
        PlatformDatabase.time(params, "from", from);
        PlatformDatabase.time(params, "to", to);
    }

    /** A timeline fetched newest first: its newest {@code cap} records, returned in time order. */
    static DataToolResult inTimeOrder(List<Map<String, Object>> fetchedNewestFirst, int cap) {
        boolean truncated = fetchedNewestFirst.size() > cap;
        List<Map<String, Object>> kept = new ArrayList<>(
                fetchedNewestFirst.subList(0, Math.min(cap, fetchedNewestFirst.size())));
        Collections.reverse(kept);
        return new DataToolResult(kept, truncated);
    }

    /** At most one record. */
    static DataToolResult single(List<Map<String, Object>> fetched) {
        if (fetched.size() > 1) {
            throw new IllegalStateException(fetched.size() + " records for one id");
        }
        return DataToolResult.of(fetched);
    }

}
