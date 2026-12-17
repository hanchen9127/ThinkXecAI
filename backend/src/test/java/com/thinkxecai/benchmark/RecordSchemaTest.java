package com.thinkxecai.benchmark;

import com.thinkxecai.benchmark.RecordTable.Column;
import com.thinkxecai.mapper.MapperTestSupport;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** The tables of {@code V15} as the import and the data tools need them (ADR 092). Only reads PostgreSQL's catalog. */
class RecordSchemaTest extends MapperTestSupport {

    private static final Pattern QUOTED = Pattern.compile("'([a-z_]+)'");

    @Test
    void everyListedColumnHasItsType() {
        for (RecordTable table : RecordTables.ALL) {
            Map<String, String> expected = table.columns().stream().collect(Collectors.toMap(Column::name,
                    column -> sqlType(column) + (column.optional() ? "" : " not null")));

            assertThat(textPairs("""
                    SELECT attname, format_type(atttypid, atttypmod) || CASE WHEN attnotnull THEN ' not null' ELSE '' END
                    FROM pg_attribute WHERE attrelid = ?::regclass AND attnum > 0""", "payment_platform." + table.name()))
                    .as(table.name()).isEqualTo(expected);
        }
    }

    private static String sqlType(Column column) {
        return switch (column.type()) {
            case TEXT -> "text";
            case TIME -> "timestamp with time zone";
            case NUMBER -> "integer";
            case AMOUNT -> "bigint";
            case FLAG -> "boolean";
            case JSON -> "jsonb";
        };
    }

    @Test
    void onlyTheKnownStatesFit() {
        Map<String, List<String>> expected = new TreeMap<>(Map.of(
                "account.production_status", List.of("active", "not_enabled", "suspended"),
                "api_key.status", List.of("active", "expiring", "revoked"),
                "customer.status", List.of("active", "deleted"),
                "payment.status", List.of("canceled", "failed", "processing", "requires_action", "succeeded"),
                "refund.status", List.of("canceled", "failed", "pending", "succeeded"),
                "refund.mode", List.of("instant", "standard"),
                "subscription.status", List.of("active", "canceled", "past_due", "trialing"),
                "invoice.status", List.of("draft", "open", "paid", "uncollectible", "void"),
                "webhook_endpoint.status", List.of("disabled", "enabled", "restricted"),
                "webhook_delivery.status", List.of("canceled", "delivered", "exhausted", "pending", "retrying")));
        RecordTables.ALL.stream()
                .filter(table -> table.columns().stream().anyMatch(column -> column.name().equals("environment")))
                .forEach(table -> expected.put(table.name() + ".environment", List.of("production", "sandbox")));

        Map<String, List<String>> actual = new TreeMap<>();
        textPairs("""
                SELECT c.relname || '.' || a.attname, pg_get_constraintdef(k.oid)
                FROM pg_constraint k JOIN pg_class c ON c.oid = k.conrelid
                JOIN pg_attribute a ON a.attrelid = c.oid AND a.attnum = k.conkey[1]
                WHERE k.contype = 'c' AND c.relnamespace = 'payment_platform'::regnamespace AND c.relname <> ?""",
                "loaded_release").forEach((column, rule) -> actual.put(column,
                QUOTED.matcher(rule).results().map(match -> match.group(1)).sorted().toList()));

        assertThat(actual).isEqualTo(expected);
    }

    /** A data tool looks records up by their own id, their account, usually over time, or the record they belong to. */
    @Test
    void theLookUpsAreIndexedAndNoIdRepeats() {
        Map<String, String> expected = new TreeMap<>();
        for (String primaryKey : List.of(
                "loaded_release(only_one)",
                "account(account_id)",
                "plan_change(plan_change_id)",
                "feature_flag(account_id, environment, feature_name)",
                "api_key(key_id)",
                "customer(customer_id)",
                "payment(payment_id)",
                "refund(refund_id)",
                "subscription(subscription_id)",
                "invoice(invoice_id)",
                "invoice_payment_attempt(invoice_id, attempt_number)",
                "event(event_id)",
                "webhook_endpoint(endpoint_id)",
                "webhook_delivery(delivery_id)",
                "webhook_delivery_attempt(attempt_id)",
                "api_request(request_id)",
                "usage_bucket(evidence_id)",
                "service_incident(incident_id)")) {
            expected.put(primaryKey, "btree primary key");
        }
        for (String index : List.of(
                "plan_change(account_id)",
                "api_key(account_id, environment)",
                "customer(account_id, environment, created_at)",
                "payment(account_id, environment, created_at)",
                "refund(payment_id)",
                "subscription(account_id, environment)",
                "invoice(subscription_id)",
                "event(account_id, environment, occurred_at)",
                "webhook_endpoint(account_id, environment)",
                "webhook_delivery(event_id)",
                "webhook_delivery(endpoint_id)",
                "webhook_delivery_attempt(delivery_id)",
                "api_request(account_id, environment, started_at)",
                "usage_bucket(account_id, environment, bucket_start)")) {
            expected.put(index, "btree");
        }

        assertThat(textPairs("""
                SELECT c.relname || substring(pg_get_indexdef(i.indexrelid) FROM '\\(.*\\)$'),
                       am.amname || CASE WHEN i.indisprimary THEN ' primary key' ELSE '' END
                FROM pg_index i JOIN pg_class c ON c.oid = i.indrelid JOIN pg_class x ON x.oid = i.indexrelid
                JOIN pg_am am ON am.oid = x.relam
                WHERE c.relnamespace = ?::regnamespace""", "payment_platform")).isEqualTo(expected);
    }

    /** The query's two columns as keys and values. */
    private Map<String, String> textPairs(String sql, String parameter) {
        Map<String, String> result = new TreeMap<>();
        jdbcTemplate.query(sql, row -> {
            result.put(row.getString(1), row.getString(2));
        }, parameter);
        return result;
    }
}
