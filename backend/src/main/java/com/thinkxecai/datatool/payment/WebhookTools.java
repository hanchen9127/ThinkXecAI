package com.thinkxecai.datatool.payment;

import static com.thinkxecai.datatool.payment.PlatformDatabase.NOT_KNOWN;
import static com.thinkxecai.datatool.payment.PlatformDatabase.known;
import static com.thinkxecai.datatool.payment.PlatformTool.optionalText;
import static com.thinkxecai.datatool.payment.PlatformTool.scope;

import com.thinkxecai.datatool.DataTool;
import com.thinkxecai.datatool.DataToolParameter;
import com.thinkxecai.datatool.DataToolResult;
import java.util.List;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

/** The group {@code query_webhooks}: webhook endpoints, events and deliveries. */
final class WebhookTools {

    static final String GROUP = "query_webhooks";

    private static final String ENDPOINT_LATER = "w.updated_at > :t";

    /** An endpoint's status at the time: as stored when not updated since, disabled by its own timestamp, else not known. */
    private static final String ENDPOINT = "SELECT 'sql:webhook_endpoint:' || w.endpoint_id AS \"evidenceId\","
            + " w.endpoint_id, w.environment, "
            + known("w.url_host", "url_host", ENDPOINT_LATER) + ", "
            + known("w.url_path_hash", "url_path_hash", ENDPOINT_LATER) + ","
            + " CASE WHEN w.updated_at <= :t THEN w.status"
            + " WHEN w.status = 'disabled' AND w.disabled_at <= :t THEN 'disabled'"
            + " ELSE '" + NOT_KNOWN + "' END AS status, "
            + known("w.api_version", "api_version", ENDPOINT_LATER) + ", "
            + known("w.secret_version", "secret_version", ENDPOINT_LATER) + ", "
            + known("w.secret_fingerprint", "secret_fingerprint", ENDPOINT_LATER) + ", "
            + known("w.retry_policy_id", "retry_policy_id", ENDPOINT_LATER) + ", w.created_at, "
            + known("w.updated_at", "updated_at", ENDPOINT_LATER) + ","
            + " CASE WHEN w.status = 'disabled' AND w.disabled_at <= :t THEN w.disabled_at END AS disabled_at"
            + " FROM payment_platform.webhook_endpoint w"
            + " WHERE w.account_id = :a AND w.environment = :e AND w.created_at <= :t";

    private static final String GET_ENDPOINT = ENDPOINT + " AND w.endpoint_id = :id";

    private static final String LIST_ENDPOINTS = "SELECT * FROM (" + ENDPOINT + ") x"
            + " WHERE (CAST(:status AS text) IS NULL OR x.status = :status)"
            + " ORDER BY x.created_at DESC, x.endpoint_id DESC LIMIT :lim";

    private static final String EVENT = "SELECT 'sql:event:' || ev.event_id AS \"evidenceId\", ev.event_id,"
            + " ev.environment, ev.event_type, ev.api_version, ev.object_type, ev.object_id, ev.occurred_at,"
            + " ev.payload_hash, ev.caused_by_request_id FROM payment_platform.event ev"
            + " WHERE ev.account_id = :a AND ev.environment = :e AND ev.occurred_at <= :t AND ev.event_id = :id";

    /**
     * A delivery at the time, from the attempts made by then: none means pending; otherwise the status the last one
     * left, except that a delivery whose attempts were all made is exhausted once no retry is due. A terminal status
     * does not change, so one reached by then is the stored one and comes with its reason. A delivery belongs to the
     * account and environment of its event.
     */
    private static final String DELIVERY = "SELECT 'sql:webhook_delivery:' || s.delivery_id AS \"evidenceId\","
            + " s.delivery_id, s.event_id, s.endpoint_id, s.status, s.attempt_count, s.first_attempt_at,"
            + " s.last_attempt_at, CASE WHEN s.status = 'retrying' THEN s.next_retry_at END AS next_attempt_at,"
            + " CASE WHEN s.delivered_at <= :t THEN s.delivered_at END AS delivered_at,"
            + " CASE WHEN s.status IN ('delivered', 'exhausted', 'canceled')"
            + " THEN s.terminal_reason END AS terminal_reason FROM ("
            + " SELECT d.delivery_id, d.event_id, d.endpoint_id, d.delivered_at,"
            + " d.terminal_reason, agg.n AS attempt_count, agg.first_at AS first_attempt_at,"
            + " agg.last_at AS last_attempt_at, last.next_retry_at,"
            + " CASE WHEN agg.n = 0 THEN CASE WHEN d.attempt_count > 0 OR d.status = 'pending' THEN 'pending'"
            + " ELSE '" + NOT_KNOWN + "' END"
            + " WHEN agg.n = d.attempt_count AND d.status = 'exhausted' THEN CASE WHEN last.next_retry_at IS NULL"
            + " OR last.next_retry_at <= :t THEN 'exhausted' ELSE 'retrying' END"
            + " ELSE last.resulting_delivery_status END AS status"
            + " FROM payment_platform.webhook_delivery d"
            + " JOIN payment_platform.event ev ON ev.event_id = d.event_id"
            + " CROSS JOIN LATERAL (SELECT count(*) AS n, min(x.attempted_at) AS first_at,"
            + " max(x.attempted_at) AS last_at FROM payment_platform.webhook_delivery_attempt x"
            + " WHERE x.delivery_id = d.delivery_id AND x.attempted_at <= :t) agg"
            + " LEFT JOIN LATERAL (SELECT x.resulting_delivery_status, x.next_retry_at"
            + " FROM payment_platform.webhook_delivery_attempt x"
            + " WHERE x.delivery_id = d.delivery_id AND x.attempted_at <= :t"
            + " ORDER BY x.attempted_at DESC, x.attempt_number DESC LIMIT 1) last ON true"
            + " WHERE d.delivery_id = :id AND ev.account_id = :a AND ev.environment = :e"
            + " AND ev.occurred_at <= :t) s";

    private WebhookTools() {
    }

    static List<DataTool> tools(PlatformDatabase db) {
        return List.of(
                PlatformTool.scoped("get_endpoint", GROUP,
                        "A webhook endpoint at the tool's time: host, status, API version, signing secret version and"
                                + " retry policy.",
                        List.of(PaymentTools.id("endpointId", "The endpoint, for example we_123.")),
                        (arguments, time, now) -> PaymentTools.byId(db, GET_ENDPOINT, arguments, time, "endpointId")),
                PlatformTool.scoped("list_endpoints", GROUP,
                        "The account's webhook endpoints in the environment, newest first.",
                        List.of(DataToolParameter.optionalEnum("status", List.of("enabled", "disabled", "restricted"),
                                "Only endpoints with this status at the tool's time.")),
                        (arguments, time, now) -> {
                            MapSqlParameterSource params = scope(arguments, time);
                            optionalText(params, "status", arguments, "status");
                            return DataToolResult.capped(db.read(reader -> reader.rows(LIST_ENDPOINTS, params)));
                        }),
                PlatformTool.scoped("get_event", GROUP,
                        "An event: its type, API version, the object it is about, and the request that caused it.",
                        List.of(PaymentTools.id("eventId", "The event, for example evt_123.")),
                        (arguments, time, now) -> PaymentTools.byId(db, EVENT, arguments, time, "eventId")),
                PlatformTool.scoped("get_delivery", GROUP,
                        "A webhook delivery at the tool's time: its event and endpoint, status, attempts made by then,"
                                + " and the next attempt.",
                        List.of(PaymentTools.id("deliveryId", "The delivery, for example whd_123.")),
                        (arguments, time, now) -> PaymentTools.byId(db, DELIVERY, arguments, time, "deliveryId")));
    }

}
