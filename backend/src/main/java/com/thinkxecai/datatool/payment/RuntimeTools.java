package com.thinkxecai.datatool.payment;

import static com.thinkxecai.datatool.payment.PlatformDatabase.NOT_KNOWN;
import static com.thinkxecai.datatool.payment.PlatformDatabase.known;
import static com.thinkxecai.datatool.payment.PlatformDatabase.until;
import static com.thinkxecai.datatool.payment.PlatformTool.optionalText;
import static com.thinkxecai.datatool.payment.PlatformTool.scope;

import com.thinkxecai.datatool.DataTool;
import com.thinkxecai.datatool.DataToolArguments;
import com.thinkxecai.datatool.DataToolParameter;
import com.thinkxecai.datatool.DataToolResult;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

/**
 * The group {@code get_runtime_state}: API requests, delivery attempts and usage, kept only for the retention of the
 * account's plan, at the tool's time and at the run's (ADR 094 §4), and the service's incidents, which belong to no
 * account.
 */
final class RuntimeTools {

    static final String GROUP = "get_runtime_state";

    private static final String PLAN = "SELECT " + AccountTools.PLAN_AT
            + " FROM payment_platform.account a WHERE a.account_id = :a AND a.created_at <= :t";

    private static final String REQUEST_LATER = "q.completed_at > :t";

    /** A request started by the time; what its response said is not known until it completed. */
    private static final String REQUEST = "SELECT 'runtime:req:' || q.request_id AS \"evidenceId\", q.request_id,"
            + " q.environment, q.service, q.region, q.method, q.route, q.api_version, q.started_at, "
            + until("q.completed_at", "completed_at") + ", "
            + known("q.http_status", "http_status", REQUEST_LATER) + ", "
            + known("q.error_code", "error_code", REQUEST_LATER) + ", "
            + known("q.latency_ms", "latency_ms", REQUEST_LATER) + ", "
            + known("q.response_object_type", "response_object_type", REQUEST_LATER) + ", "
            + known("q.response_object_id", "response_object_id", REQUEST_LATER) + ", q.retry_parent_request_id, "
            + known("q.request_details", "request_details", REQUEST_LATER)
            + " FROM payment_platform.api_request q WHERE q.account_id = :a AND q.environment = :e"
            + " AND q.started_at <= :t AND q.started_at >= :since";

    private static final String GET_REQUEST = REQUEST + " AND q.request_id = :id";

    private static final String LIST_REQUESTS = REQUEST + " AND q.started_at >= :from AND q.started_at <= :to"
            + " AND (CAST(:status AS integer) IS NULL OR (q.http_status = :status AND q.completed_at <= :t))"
            + " AND (CAST(:code AS text) IS NULL OR (q.error_code = :code AND q.completed_at <= :t))"
            + " AND (CAST(:route AS text) IS NULL OR q.route = :route)"
            + " AND (NOT CAST(:failed AS boolean) OR (q.http_status >= 400 AND q.completed_at <= :t))"
            + " ORDER BY q.started_at DESC, q.request_id DESC LIMIT :lim";

    private static final String DELIVERY_ATTEMPTS = "SELECT 'runtime:attempt:' || x.attempt_id AS \"evidenceId\","
            + " x.attempt_id, x.delivery_id, x.event_id, x.endpoint_id, x.attempt_number, x.attempted_at,"
            + " x.http_status, x.latency_ms, x.response_kind, x.error_code, x.secret_version, x.signature_timestamp,"
            + " x.verification_details, x.next_retry_at, x.resulting_delivery_status"
            + " FROM payment_platform.webhook_delivery_attempt x"
            + " JOIN payment_platform.event ev ON ev.event_id = x.event_id"
            + " WHERE x.delivery_id = :id AND ev.account_id = :a AND ev.environment = :e"
            + " AND x.attempted_at <= :t AND x.attempted_at >= :since"
            + " ORDER BY x.attempted_at DESC, x.attempt_number DESC LIMIT :lim";

    /** Usage buckets in the window that had ended by the time, so none counts a later request. */
    private static final String USAGE = "SELECT u.evidence_id AS \"evidenceId\", u.environment, u.bucket_start,"
            + " u.bucket_width_seconds, u.plan_effective_at_bucket, u.request_count, u.success_count, u.error_count,"
            + " u.rate_limited_count, u.burst_peak_10s FROM payment_platform.usage_bucket u"
            + " WHERE u.account_id = :a AND u.environment = :e AND u.bucket_start >= :from AND u.bucket_start <= :to"
            + " AND u.bucket_start >= :since AND u.bucket_start + make_interval(secs => u.bucket_width_seconds) <= :t"
            + " ORDER BY u.bucket_start DESC, u.evidence_id DESC LIMIT :lim";

    private static final String TIMELINE_ENTRIES = "jsonb_array_elements(i.timeline) e"
            + " WHERE (e->>'at')::timestamptz <= :t";

    /**
     * Incidents started by the time, with their status and timeline as of then. Without an id, only those open at
     * some time in the window: started by its end, and not resolved before its start.
     */
    private static final String INCIDENTS = "SELECT 'runtime:incident:' || i.incident_id AS \"evidenceId\","
            + " i.incident_id, i.service, i.region,"
            + " COALESCE((SELECT e->>'status' FROM " + TIMELINE_ENTRIES
            + " ORDER BY (e->>'at')::timestamptz DESC LIMIT 1), '" + NOT_KNOWN + "') AS status,"
            + " i.impact, i.affected_error_codes, i.started_at, " + until("i.identified_at", "identified_at") + ", "
            + until("i.resolved_at", "resolved_at") + ","
            + " (SELECT COALESCE(jsonb_agg(e ORDER BY (e->>'at')::timestamptz), '[]'::jsonb) FROM "
            + TIMELINE_ENTRIES + ") AS timeline"
            + " FROM payment_platform.service_incident i WHERE i.started_at <= :t"
            + " AND (CAST(:incident AS text) IS NOT NULL OR (i.started_at <= :to"
            + " AND (i.resolved_at IS NULL OR i.resolved_at > :t OR i.resolved_at >= :from)))"
            + " AND (CAST(:incident AS text) IS NULL OR i.incident_id = :incident)"
            + " AND (CAST(:service AS text) IS NULL OR i.service = :service)"
            + " AND (CAST(:region AS text) IS NULL OR i.region = :region)"
            + " ORDER BY i.started_at DESC, i.incident_id DESC LIMIT :lim";

    private RuntimeTools() {
    }

    static List<DataTool> tools(PlatformDatabase db, RetentionPeriods retention) {
        return List.of(
                PlatformTool.scoped("get_request", GROUP,
                        "An API request kept by the plan's log retention: route, status, error code, latency, and the"
                                + " object it returned.",
                        List.of(PaymentTools.id("requestId", "The request, for example req_123.")),
                        (arguments, time, now) -> retained(db, retention, arguments, time, now, params -> {
                            PlatformDatabase.text(params, "id", arguments.text("requestId"));
                            return params;
                        }, GET_REQUEST, PlatformTool::single)),
                PlatformTool.scoped("list_requests", GROUP,
                        "The account's API requests started in a window and kept by the plan's log retention, newest"
                                + " first.",
                        List.of(PlatformTool.FROM_PARAMETER, PlatformTool.TO_PARAMETER,
                                DataToolParameter.optional("httpStatus", DataToolParameter.Type.INTEGER,
                                        "Only requests answered with this HTTP status."),
                                DataToolParameter.optional("errorCode", DataToolParameter.Type.TEXT,
                                        "Only requests that failed with this error code."),
                                DataToolParameter.optional("route", DataToolParameter.Type.TEXT,
                                        "Only requests to this route, for example /v1/payments."),
                                DataToolParameter.optional("failedOnly", DataToolParameter.Type.BOOLEAN,
                                        "Only requests answered with an HTTP status of 400 or more.")),
                        (arguments, time, now) -> retained(db, retention, arguments, time, now, params -> {
                            PlatformTool.window(params, arguments, time);
                            params.addValue("status", arguments.has("httpStatus") ? arguments.number("httpStatus")
                                    : null, Types.INTEGER);
                            optionalText(params, "code", arguments, "errorCode");
                            optionalText(params, "route", arguments, "route");
                            params.addValue("failed", arguments.has("failedOnly") && arguments.flag("failedOnly"),
                                    Types.BOOLEAN);
                            return params;
                        }, LIST_REQUESTS, DataToolResult::capped)),
                PlatformTool.scoped("get_delivery_timeline", GROUP,
                        "A webhook delivery's attempts made by the tool's time and kept by the plan's log retention, in"
                                + " time order: HTTP status, latency, error, signature check and next retry.",
                        List.of(PaymentTools.id("deliveryId", "The delivery, for example whd_123.")),
                        (arguments, time, now) -> retained(db, retention, arguments, time, now, params -> {
                            PlatformDatabase.text(params, "id", arguments.text("deliveryId"));
                            return params;
                        }, DELIVERY_ATTEMPTS, rows -> PlatformTool.inTimeOrder(rows, DataToolResult.ROW_CAP))),
                PlatformTool.scoped("get_usage", GROUP,
                        "The account's usage buckets in a window that had ended by the tool's time and are kept by the"
                                + " plan's log retention, newest first: requests, errors, rate limiting and bursts.",
                        List.of(PlatformTool.FROM_PARAMETER, PlatformTool.TO_PARAMETER),
                        (arguments, time, now) -> retained(db, retention, arguments, time, now, params -> {
                            PlatformTool.window(params, arguments, time);
                            return params;
                        }, USAGE, DataToolResult::capped)),
                PlatformTool.unscoped("get_service_status", GROUP,
                        "The service's incidents open at some time in a window, newest first, each with its status"
                                + " and timeline at the tool's time. With an incidentId, that incident, whatever the"
                                + " window.",
                        List.of(DataToolParameter.optional("incidentId", DataToolParameter.Type.ID,
                                        "One incident, for example inc_123."),
                                DataToolParameter.optional("service", DataToolParameter.Type.TEXT,
                                        "Only incidents of this service, for example payments."),
                                DataToolParameter.optional("region", DataToolParameter.Type.TEXT,
                                        "Only incidents in this region."),
                                PlatformTool.FROM_PARAMETER, PlatformTool.TO_PARAMETER),
                        (arguments, time, now) -> {
                            MapSqlParameterSource params = new MapSqlParameterSource();
                            PlatformDatabase.time(params, "t", time);
                            params.addValue("lim", PlatformDatabase.FETCH);
                            PlatformTool.window(params, arguments, time);
                            optionalText(params, "incident", arguments, "incidentId");
                            optionalText(params, "service", arguments, "service");
                            optionalText(params, "region", arguments, "region");
                            return DataToolResult.capped(db.read(reader -> reader.rows(INCIDENTS, params)));
                        }));
    }

    /**
     * Runs {@code sql} with {@code :since}, the later of two starts (ADR 094 §4): the retention of the plan the account
     * had at {@code time}, counted back from it, and the retention of its plan at the run clock's {@code now}, counted
     * back from now, so an earlier time never brings back a log the platform no longer keeps. An account that did not
     * exist at {@code time} has no records; a plan without a retention fails, naming the setting.
     */
    private static DataToolResult retained(PlatformDatabase db, RetentionPeriods retention, DataToolArguments arguments,
                                           OffsetDateTime time, OffsetDateTime now,
                                           Function<MapSqlParameterSource, MapSqlParameterSource> bind, String sql,
                                           Function<List<Map<String, Object>>, DataToolResult> result) {
        MapSqlParameterSource params = bind.apply(scope(arguments, time));
        MapSqlParameterSource atNow = scope(arguments, now);
        return db.read(reader -> {
            String plan = reader.value(PLAN, params, String.class);
            if (plan == null) {
                return DataToolResult.of(List.of());
            }
            String planNow = reader.value(PLAN, atNow, String.class);
            OffsetDateTime since = time.minus(retention.of(plan));
            OffsetDateTime sinceNow = now.minus(retention.of(planNow));
            PlatformDatabase.time(params, "since", sinceNow.isAfter(since) ? sinceNow : since);
            return result.apply(reader.rows(sql, params));
        });
    }

}
