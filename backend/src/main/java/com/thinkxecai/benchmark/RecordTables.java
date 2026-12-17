package com.thinkxecai.benchmark;

import com.thinkxecai.benchmark.RecordTable.Column;
import com.thinkxecai.benchmark.RecordTable.Type;

import java.util.List;

/**
 * The fixed list of what an import stores of a release's records (ADR 092). Left out on purpose: the audit journal and
 * the simulator's own tables, which tell the answers; {@code scenario_id}, which links a record to its question; and
 * what is the same or empty in every record ({@code run_id}, {@code schema_version}, {@code idempotency_key_hash}, and
 * the table of webhook subscriptions, which would read as "subscribed to nothing").
 */
final class RecordTables {

    static final String RUNTIME = "data/generated/canonical/runtime/";

    static final List<RecordTable> ALL = List.of(
            table("account", "accounts", text("account_id"), text("name"), text("primary_region"),
                    text("default_api_version"), text("production_status"), text("current_plan"),
                    time("billing_cycle_anchor"), time("created_at"), time("updated_at")),
            table("plan_change", "plan_changes", text("plan_change_id"), text("account_id"), text("from_plan"),
                    text("to_plan"), time("requested_at"), time("effective_at"), text("status")),
            table("feature_flag", "feature_flags", text("account_id"), text("environment"), text("feature_name"),
                    flag("enabled"), time("effective_at"), time("updated_at")),
            table("api_key", "api_keys", text("key_id"), text("account_id"), text("environment"), text("key_type"),
                    text("key_prefix"), text("key_fingerprint"), json("scopes").from("scopes_json"), text("status"),
                    time("created_at"), time("expires_at").orEmpty(), time("revoked_at").orEmpty(),
                    text("replaced_by_key_id").orEmpty()),
            table("customer", "customers", text("customer_id"), text("account_id"), text("environment"),
                    text("email").orEmpty(), text("name").orEmpty(), json("metadata").from("metadata_json"),
                    text("status"), time("created_at"), time("updated_at"), time("deleted_at").orEmpty()),
            table("payment", "payments", text("payment_id"), text("account_id"), text("environment"),
                    text("customer_id").orEmpty(), amount("amount"), text("currency"), text("status"),
                    text("api_version"), text("payment_method_profile_id").orEmpty(), text("failure_code").orEmpty(),
                    text("failure_category").orEmpty(), text("created_by_request_id").orEmpty(), time("created_at"),
                    time("updated_at"), time("succeeded_at").orEmpty(), time("terminal_at").orEmpty()),
            table("refund", "refunds", text("refund_id"), text("payment_id").orEmpty(), text("account_id"),
                    text("environment"), amount("amount"), text("currency"), text("status"), text("mode"),
                    text("failure_code").orEmpty(), text("created_by_request_id").orEmpty(), time("created_at"),
                    time("updated_at"), time("completed_at").orEmpty()),
            table("subscription", "subscriptions", text("subscription_id"), text("account_id"), text("environment"),
                    text("customer_id").orEmpty(), text("status"), amount("amount"), text("currency"),
                    text("billing_interval").from("interval"), time("trial_end_at").orEmpty(),
                    flag("cancel_at_period_end"), time("current_period_start"), time("current_period_end"),
                    time("created_at"), time("updated_at"), time("canceled_at").orEmpty()),
            table("invoice", "invoices", text("invoice_id"), text("subscription_id").orEmpty(), text("account_id"),
                    text("environment"), text("status"), amount("amount_due"), amount("amount_paid"), text("currency"),
                    time("period_start"), time("period_end"), time("finalized_at").orEmpty(),
                    time("paid_at").orEmpty()),
            table("invoice_payment_attempt", "invoice_payment_attempts", text("invoice_id"), number("attempt_number"),
                    text("payment_id"), time("scheduled_at"), time("executed_at"), text("outcome")),
            table("event", "events", text("event_id"), text("account_id"), text("environment"), text("event_type"),
                    text("api_version"), text("object_type").orEmpty(), text("object_id").orEmpty(),
                    time("occurred_at"), text("payload_hash"), text("caused_by_request_id").orEmpty()),
            table("webhook_endpoint", "webhook_endpoints", text("endpoint_id"), text("account_id"), text("environment"),
                    text("url_host"), text("url_path_hash"), text("status"), text("api_version"),
                    number("secret_version"), text("secret_fingerprint"), text("retry_policy_id"), time("created_at"),
                    time("updated_at"), time("disabled_at").orEmpty()),
            table("webhook_delivery", "webhook_deliveries", text("delivery_id"), text("event_id").orEmpty(),
                    text("endpoint_id").orEmpty(), text("status"), number("attempt_count"),
                    time("first_attempt_at").orEmpty(), time("last_attempt_at").orEmpty(),
                    time("next_attempt_at").orEmpty(), time("delivered_at").orEmpty(),
                    text("terminal_reason").orEmpty()),
            table("webhook_delivery_attempt", RUNTIME + "webhook_delivery_attempts.jsonl", text("attempt_id"),
                    text("delivery_id"), text("event_id"), text("endpoint_id"), number("attempt_number"),
                    time("attempted_at"), number("http_status"), number("latency_ms"), text("response_kind"),
                    text("error_code").orEmpty(), number("secret_version"), time("signature_timestamp"),
                    json("verification_details"), time("next_retry_at").orEmpty(), text("resulting_delivery_status")),
            table("api_request", RUNTIME + "api_requests.jsonl", text("request_id"), text("account_id"),
                    text("environment"), text("service"), text("region"), text("method"), text("route"),
                    text("api_version"), time("started_at"), time("completed_at"), number("http_status"),
                    text("error_code").orEmpty(), number("latency_ms"), text("response_object_type").orEmpty(),
                    text("response_object_id").orEmpty(), text("retry_parent_request_id").orEmpty(),
                    json("request_details")),
            table("usage_bucket", RUNTIME + "usage_buckets.jsonl", text("evidence_id"), text("account_id"),
                    text("environment"), time("bucket_start"), number("bucket_width_seconds"),
                    text("plan_effective_at_bucket"), number("request_count"), number("success_count"),
                    number("error_count"), number("rate_limited_count"), number("burst_peak_10s")),
            table("service_incident", RUNTIME + "service_incidents.jsonl", text("incident_id"), text("service"),
                    text("region"), text("status"), text("impact"), json("affected_error_codes"), time("started_at"),
                    time("identified_at"), time("resolved_at").orEmpty(), json("timeline")));

    /** The JSON Lines files a release must have. */
    static final List<String> RUNTIME_FILES =
            ALL.stream().filter(RecordTable::isRuntime).map(RecordTable::source).toList();

    private RecordTables() {
    }

    private static RecordTable table(String name, String source, Column... columns) {
        return new RecordTable(name, source, List.of(columns));
    }

    private static Column text(String name) {
        return new Column(name, name, Type.TEXT, false);
    }

    private static Column time(String name) {
        return new Column(name, name, Type.TIME, false);
    }

    private static Column number(String name) {
        return new Column(name, name, Type.NUMBER, false);
    }

    /** Money in the currency's smallest unit, which may need more than 32 bits. */
    private static Column amount(String name) {
        return new Column(name, name, Type.AMOUNT, false);
    }

    private static Column flag(String name) {
        return new Column(name, name, Type.FLAG, false);
    }

    private static Column json(String name) {
        return new Column(name, name, Type.JSON, false);
    }
}
