package com.thinkxecai.datatool.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thinkxecai.agent.tool.ToolCallFailure;
import com.thinkxecai.datatool.DataTool;
import com.thinkxecai.datatool.DataToolArguments;
import com.thinkxecai.datatool.DataToolCall;
import com.thinkxecai.datatool.DataToolResult;
import com.thinkxecai.db.OwnDatabase;
import com.thinkxecai.evaluation.scoring.Trajectory;
import com.thinkxecai.mapper.MapperTestSupport;
import com.thinkxecai.model.ToolFailureKind;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The payment platform pack's tools over the fixture records (spec data-tool-packs), on a database of their own: each
 * tool's scope, the state at an earlier time, retention, the cap, and the evidence ids.
 */
@ContextConfiguration(initializers = OwnDatabase.class)
@TestPropertySource(properties = "thinkxecai.data-tools.retention=basic=7d,pro=30d")
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PaymentPlatformPackTest extends MapperTestSupport {

    private static final String A = "acct_fixture_a";
    private static final String EVIDENCE = DataToolResult.EVIDENCE_ID;
    private static final String NOT_KNOWN = PlatformDatabase.NOT_KNOWN;

    @Autowired
    private PaymentPlatformPack pack;

    @Autowired
    private PlatformDatabase db;

    @Autowired
    private javax.sql.DataSource dataSource;

    @BeforeAll
    void loadTheFixture() {
        OwnDatabase.clearRecords(jdbcTemplate);
        new ResourceDatabasePopulator(new ClassPathResource("payment-platform-fixture.sql")).execute(dataSource);
    }

    // ---- helpers ----

    private DataTool tool(String name) {
        return pack.tools().stream().filter(tool -> tool.name().equals(name)).findFirst().orElseThrow();
    }

    /** Calls {@code name} at {@code at}, the run clock's time too, for account a in production, with {@code extra}. */
    private DataToolResult call(String name, String at, Object... extra) {
        return callWithClock(name, at, at, extra);
    }

    /** Calls {@code name} at {@code at} for account a in production while the run clock reads {@code now}. */
    private DataToolResult callWithClock(String name, String at, String now, Object... extra) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("accountId", A);
        values.put("environment", "production");
        return run(name, at, now, values, extra);
    }

    /** Calls {@code name} at {@code at} with only {@code extra} name-value pairs. */
    private DataToolResult callBare(String name, String at, Object... extra) {
        return run(name, at, at, new LinkedHashMap<>(), extra);
    }

    private DataToolResult run(String name, String at, String now, Map<String, Object> values, Object... extra) {
        for (int i = 0; i < extra.length; i += 2) {
            String key = (String) extra[i];
            Object value = extra[i + 1];
            values.put(key, value instanceof String text && (key.equals("from") || key.equals("to"))
                    ? OffsetDateTime.parse(text) : value);
        }
        return tool(name).run(DataToolArguments.of(values),
                new DataToolCall(OffsetDateTime.parse(at), OffsetDateTime.parse(now)));
    }

    private static Map<String, Object> only(DataToolResult result) {
        assertThat(result.records()).hasSize(1);
        assertThat(result.truncated()).isFalse();
        return result.records().getFirst();
    }

    private static List<String> ids(DataToolResult result) {
        return result.evidenceIds();
    }

    // ---- the pack ----

    @Test
    void thePackHasTwentyToolsInFourGroups() {
        assertThat(pack.name()).isEqualTo("payment_platform");
        Map<String, List<String>> byGroup = new LinkedHashMap<>();
        pack.tools().forEach(tool -> byGroup.computeIfAbsent(tool.group(), g -> new java.util.ArrayList<>())
                .add(tool.name()));
        assertThat(byGroup).containsExactly(
                Map.entry("query_accounts",
                        List.of("get_account", "list_api_keys", "get_feature_flags", "get_plan_timeline")),
                Map.entry("query_payments", List.of("get_payment", "list_payments", "get_refund",
                        "get_subscription", "get_invoice_timeline", "get_customer", "list_customers")),
                Map.entry("query_webhooks", List.of("get_endpoint", "list_endpoints", "get_event", "get_delivery")),
                Map.entry("get_runtime_state", List.of("get_request", "list_requests", "get_delivery_timeline",
                        "get_usage", "get_service_status")));
    }

    /** A case names a lookup as {@code <group>.<operation>}; scoring reads the pack's tools that way (ADR 099 §5). */
    @Test
    void everyToolIsAnOperationACaseMayName() {
        Map<String, String> operations = Trajectory.operations(pack.tools());

        assertThat(operations).hasSize(20);
        pack.tools().forEach(tool ->
                assertThat(operations).containsEntry(tool.name(), tool.group() + "." + tool.name()));
        assertThat(operations).containsEntry("get_account", "query_accounts.get_account")
                .containsEntry("get_invoice_timeline", "query_payments.get_invoice_timeline")
                .containsEntry("get_delivery", "query_webhooks.get_delivery")
                .containsEntry("get_service_status", "get_runtime_state.get_service_status");
    }

    @Test
    void everyToolButTheServiceStatusRequiresTheAccountAndEnvironment() {
        for (DataTool tool : pack.tools()) {
            boolean scoped = tool.parameters().stream()
                    .anyMatch(p -> p.name().equals("accountId") && p.required())
                    && tool.parameters().stream().anyMatch(p -> p.name().equals("environment") && p.required()
                    && p.values().equals(List.of("sandbox", "production")));
            assertThat(scoped).as(tool.name()).isEqualTo(!tool.name().equals("get_service_status"));
        }
    }

    @Test
    void theTransactionIsReadOnly() {
        assertThatThrownBy(() -> db.read(reader -> reader.rows(
                "INSERT INTO payment_platform.account VALUES ('acct_x', 'x', 'x', 'x', 'active', 'basic', now(),"
                        + " now(), now()) RETURNING account_id", new org.springframework.jdbc.core.namedparam
                        .MapSqlParameterSource())))
                .hasMessageContaining("read-only transaction");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM payment_platform.account WHERE account_id = 'acct_x'", Integer.class)).isZero();
    }

    // ---- query_accounts ----

    @Nested
    class Accounts {

        @Test
        void anAccountHasThePlanItHadThenAndHidesFieldsUpdatedLater() {
            Map<String, Object> before = only(call("get_account", "2026-03-03T00:00:00Z"));
            assertThat(before).containsEntry(EVIDENCE, "sql:account:acct_fixture_a")
                    .containsEntry("current_plan", "basic").containsEntry("name", NOT_KNOWN)
                    .containsEntry("updated_at", NOT_KNOWN).containsEntry("created_at", "2025-10-01T00:00:00Z");
            Map<String, Object> after = only(call("get_account", "2026-03-06T00:00:00Z"));
            assertThat(after).containsEntry("current_plan", "pro").containsEntry("name", "Harbour Ferries");
        }

        @Test
        void anAccountCreatedLaterIsNotReturned() {
            assertThat(call("get_account", "2026-03-03T00:00:00Z", "accountId", "acct_fixture_late").records())
                    .isEmpty();
        }

        @Test
        void apiKeysAreNewestFirstWithTheirStatusThen() {
            DataToolResult before = call("list_api_keys", "2026-03-03T00:00:00Z");
            assertThat(ids(before)).containsExactly("sql:api_key:key_fixture_4", "sql:api_key:key_fixture_2",
                    "sql:api_key:key_fixture_1");
            assertThat(before.records().get(0)).containsEntry("status", NOT_KNOWN).containsEntry("revoked_at", null);
            assertThat(before.records().get(1)).containsEntry("status", "active").containsEntry("expires_at", null)
                    .containsEntry("replaced_by_key_id", null);

            DataToolResult after = call("list_api_keys", "2026-03-06T00:00:00Z");
            assertThat(ids(after)).containsExactly("sql:api_key:key_fixture_3", "sql:api_key:key_fixture_4",
                    "sql:api_key:key_fixture_2", "sql:api_key:key_fixture_1");
            assertThat(after.records().get(1)).containsEntry("status", "revoked")
                    .containsEntry("revoked_at", "2026-03-05T00:00:00Z");
            assertThat(after.records().get(2)).containsEntry("status", "expiring")
                    .containsEntry("replaced_by_key_id", "key_fixture_3")
                    .containsEntry("expires_at", "2026-03-11T00:00:00Z");
            assertThat(ids(call("list_api_keys", "2026-03-06T00:00:00Z", "status", "revoked")))
                    .containsExactly("sql:api_key:key_fixture_4");
        }

        @Test
        void aFlagSetLaterIsNotKnown() {
            DataToolResult flags = call("get_feature_flags", "2026-03-03T00:00:00Z");
            assertThat(ids(flags)).containsExactly("sql:feature_flag:acct_fixture_a:production:beta_dashboard",
                    "sql:feature_flag:acct_fixture_a:production:instant_refunds");
            assertThat(flags.records().get(0)).containsEntry("enabled", false);
            assertThat(flags.records().get(1)).containsEntry("enabled", NOT_KNOWN)
                    .containsEntry("effective_at", NOT_KNOWN);
            assertThat(call("get_feature_flags", "2026-03-06T00:00:00Z").records().get(1))
                    .containsEntry("enabled", true);
        }

        @Test
        void aPlanChangeIsScheduledUntilItTakesEffect() {
            assertThat(call("get_plan_timeline", "2026-03-03T00:00:00Z").records()).isEmpty();
            Map<String, Object> requested = only(call("get_plan_timeline", "2026-03-04T12:00:00Z"));
            assertThat(requested).containsEntry(EVIDENCE, "sql:account_plan:pc_fixture_1")
                    .containsEntry("status", "scheduled");
            assertThat(only(call("get_plan_timeline", "2026-03-06T00:00:00Z"))).containsEntry("status", "effective");
        }

        @Test
        void aPlanChangeCanceledAndDueLaterIsNotKnown() {
            Map<String, Object> before = only(call("get_plan_timeline", "2026-03-05T00:00:00Z",
                    "accountId", "acct_fixture_b"));
            assertThat(before).containsEntry(EVIDENCE, "sql:account_plan:pc_fixture_2").containsEntry("status", NOT_KNOWN);
            assertThat(only(call("get_plan_timeline", "2026-03-25T00:00:00Z", "accountId", "acct_fixture_b")))
                    .containsEntry("status", "canceled");
            assertThat(only(call("get_account", "2026-03-25T00:00:00Z", "accountId", "acct_fixture_b")))
                    .as("a canceled change never sets the plan").containsEntry("current_plan", "basic");
        }
    }

    // ---- query_payments ----

    @Nested
    class Payments {

        @Test
        void aPaymentHasItsEvidenceId() {
            assertThat(only(call("get_payment", "2026-03-03T00:00:00Z", "paymentId", "pay_fixture_1")))
                    .containsEntry(EVIDENCE, "sql:payment:pay_fixture_1").containsEntry("status", "succeeded")
                    .containsEntry("amount", 1000L);
        }

        @Test
        void aPaymentCreatedLaterIsNotReturned() {
            assertThat(call("get_payment", "2026-03-01T00:00:00Z", "paymentId", "pay_fixture_1").records()).isEmpty();
        }

        @Test
        void aPaymentOfAnotherAccountIsNotReturned() {
            assertThat(call("get_payment", "2026-03-03T00:00:00Z", "paymentId", "pay_fixture_3").records()).isEmpty();
        }

        @Test
        void anUnknownPaymentIdHasNoRecords() {
            DataToolResult result = call("get_payment", "2026-03-03T00:00:00Z", "paymentId", "pay_fixture_none");
            assertThat(result.records()).isEmpty();
            assertThat(result.truncated()).isFalse();
        }

        @Test
        void theOtherEnvironmentHasNoPayments() {
            assertThat(call("list_payments", "2026-03-03T00:00:00Z", "environment", "sandbox",
                    "from", "2026-01-01T00:00:00Z").records()).isEmpty();
        }

        @Test
        void aPaymentSettledLaterHasNoKnownStatus() {
            Map<String, Object> before = only(call("get_payment", "2026-03-02T00:00:00Z", "paymentId", "pay_fixture_2"));
            assertThat(before).containsEntry("status", NOT_KNOWN).containsEntry("succeeded_at", null)
                    .containsEntry("terminal_at", null).containsEntry("updated_at", NOT_KNOWN);
            assertThat(only(call("get_payment", "2026-03-04T00:00:00Z", "paymentId", "pay_fixture_2")))
                    .containsEntry("status", "succeeded").containsEntry("succeeded_at", "2026-03-03T00:00:00Z");
        }

        @Test
        void aFailedPaymentHasItsFailureOnlyOnceItFailed() {
            assertThat(only(call("get_payment", "2026-03-02T11:00:01Z", "paymentId", "pay_fixture_5")))
                    .containsEntry("status", NOT_KNOWN).containsEntry("failure_code", null)
                    .containsEntry("failure_category", null);
            assertThat(only(call("get_payment", "2026-03-02T12:00:00Z", "paymentId", "pay_fixture_5")))
                    .containsEntry("status", "failed").containsEntry("failure_code", "card_declined")
                    .containsEntry("failure_category", "issuer");
        }

        @Test
        void paymentsAreNewestFirstAndFiltered() {
            assertThat(ids(call("list_payments", "2026-03-03T00:00:00Z", "from", "2026-02-20T00:00:00Z")))
                    .containsExactly("sql:payment:pay_fixture_5", "sql:payment:pay_fixture_1",
                            "sql:payment:pay_fixture_2", "sql:payment:pay_fixture_7", "sql:payment:pay_fixture_6");
            assertThat(ids(call("list_payments", "2026-03-02T12:00:00Z", "from", "2026-02-20T00:00:00Z",
                    "status", "succeeded")))
                    .containsExactly("sql:payment:pay_fixture_1", "sql:payment:pay_fixture_7");
            assertThat(ids(call("list_payments", "2026-03-03T00:00:00Z", "from", "2026-02-20T00:00:00Z",
                    "customerId", "cus_fixture_3"))).containsExactly("sql:payment:pay_fixture_5");
            assertThat(ids(call("list_payments", "2026-03-03T00:00:00Z")))
                    .as("the last 24 hours by default")
                    .containsExactly("sql:payment:pay_fixture_5", "sql:payment:pay_fixture_1");
        }

        @Test
        void aRefundThatSucceededLaterIsPending() {
            Map<String, Object> before = only(call("get_refund", "2026-03-03T12:00:00Z", "refundId", "re_fixture_1"));
            assertThat(before).containsEntry(EVIDENCE, "sql:refund:re_fixture_1").containsEntry("status", "pending")
                    .containsEntry("completed_at", null);
            assertThat(only(call("get_refund", "2026-03-05T00:00:00Z", "refundId", "re_fixture_1")))
                    .containsEntry("status", "succeeded").containsEntry("completed_at", "2026-03-04T00:00:00Z");
        }

        @Test
        void aRefundThatFailedLaterHasNoFailureBefore() {
            assertThat(only(call("get_refund", "2026-03-03T12:00:00Z", "refundId", "re_fixture_2")))
                    .containsEntry("status", "pending").containsEntry("failure_code", null);
            assertThat(only(call("get_refund", "2026-03-05T00:00:00Z", "refundId", "re_fixture_2")))
                    .containsEntry("status", "failed").containsEntry("failure_code", "expired_card");
        }

        @Test
        void aSubscriptionCanceledLater() {
            assertThat(only(call("get_subscription", "2026-01-15T00:00:00Z", "subscriptionId", "sub_fixture_1")))
                    .containsEntry(EVIDENCE, "sql:subscription:sub_fixture_1").containsEntry("status", "trialing")
                    .as("the stored period started later").containsEntry("current_period_start", NOT_KNOWN)
                    .containsEntry("current_period_end", NOT_KNOWN);
            Map<String, Object> before = only(call("get_subscription", "2026-03-03T00:00:00Z",
                    "subscriptionId", "sub_fixture_1"));
            assertThat(before).containsEntry("status", NOT_KNOWN).containsEntry("canceled_at", null)
                    .containsEntry("amount", NOT_KNOWN)
                    .containsEntry("current_period_start", "2026-02-24T00:00:00Z");
            assertThat(only(call("get_subscription", "2026-03-06T00:00:00Z", "subscriptionId", "sub_fixture_1")))
                    .containsEntry("status", "canceled").containsEntry("amount", 1500L);
        }

        @Test
        void anInvoiceAndItsAttemptsAtEachTime() {
            assertThat(call("get_invoice_timeline", "2026-02-20T00:00:00Z", "invoiceId", "in_fixture_1").records())
                    .as("before its period ended").isEmpty();
            assertThat(only(call("get_invoice_timeline", "2026-02-24T00:30:00Z", "invoiceId", "in_fixture_1")))
                    .containsEntry("status", "draft").containsEntry("finalized_at", null);

            DataToolResult open = call("get_invoice_timeline", "2026-02-25T00:00:00Z", "invoiceId", "in_fixture_1");
            assertThat(ids(open)).containsExactly("sql:invoice:in_fixture_1", "sql:invoice_attempt:in_fixture_1:1");
            assertThat(open.records().getFirst()).containsEntry("status", "open").containsEntry("amount_paid", NOT_KNOWN)
                    .containsEntry("paid_at", null);

            DataToolResult paid = call("get_invoice_timeline", "2026-02-28T00:00:00Z", "invoiceId", "in_fixture_1");
            assertThat(ids(paid)).containsExactly("sql:invoice:in_fixture_1", "sql:invoice_attempt:in_fixture_1:1",
                    "sql:invoice_attempt:in_fixture_1:2");
            assertThat(paid.records().getFirst()).containsEntry("status", "paid").containsEntry("amount_paid", 1500L);
        }

        @Test
        void anInvoiceFinalizedBeforeItsPeriodEnded() {
            assertThat(call("get_invoice_timeline", "2026-03-01T00:30:00Z", "invoiceId", "in_fixture_2").records())
                    .isEmpty();
            assertThat(only(call("get_invoice_timeline", "2026-03-03T00:00:00Z", "invoiceId", "in_fixture_2")))
                    .containsEntry(EVIDENCE, "sql:invoice:in_fixture_2").containsEntry("status", "open");
        }

        @Test
        void aCustomerAtEachTime() {
            assertThat(only(call("get_customer", "2026-03-03T00:00:00Z", "customerId", "cus_fixture_1")))
                    .containsEntry(EVIDENCE, "sql:customer:cus_fixture_1").containsEntry("email", NOT_KNOWN)
                    .containsEntry("status", "active");
            assertThat(only(call("get_customer", "2026-03-06T00:00:00Z", "customerId", "cus_fixture_1")))
                    .containsEntry("email", "new@example.com");
            assertThat(only(call("get_customer", "2026-03-03T00:00:00Z", "customerId", "cus_fixture_2")))
                    .containsEntry("status", "active").containsEntry("deleted_at", null);
            assertThat(only(call("get_customer", "2026-03-06T00:00:00Z", "customerId", "cus_fixture_2")))
                    .containsEntry("status", "deleted");
        }

        @Test
        void customersByEmailAndStatus() {
            assertThat(ids(call("list_customers", "2026-03-03T00:00:00Z", "email", "sea@example.com")))
                    .containsExactly("sql:customer:cus_fixture_3");
            assertThat(call("list_customers", "2026-03-03T00:00:00Z", "email", "new@example.com").records())
                    .as("an email set later does not match").isEmpty();
            assertThat(call("list_customers", "2026-03-03T00:00:00Z", "status", "deleted").records()).isEmpty();
            assertThat(ids(call("list_customers", "2026-03-06T00:00:00Z", "status", "deleted")))
                    .containsExactly("sql:customer:cus_fixture_2");
            assertThat(ids(call("list_customers", "2026-03-03T00:00:00Z"))).containsExactly(
                    "sql:customer:cus_fixture_3", "sql:customer:cus_fixture_2", "sql:customer:cus_fixture_1");
        }
    }

    // ---- query_webhooks ----

    @Nested
    class Webhooks {

        @Test
        void anEndpointUpdatedLaterHasNoKnownStatus() {
            assertThat(only(call("get_endpoint", "2026-03-03T00:00:00Z", "endpointId", "we_fixture_1")))
                    .containsEntry(EVIDENCE, "sql:webhook_endpoint:we_fixture_1").containsEntry("status", NOT_KNOWN)
                    .containsEntry("url_host", NOT_KNOWN).containsEntry("disabled_at", null);
            assertThat(only(call("get_endpoint", "2026-03-06T00:00:00Z", "endpointId", "we_fixture_1")))
                    .containsEntry("status", "disabled").containsEntry("disabled_at", "2026-03-05T00:00:00Z");
            assertThat(only(call("get_endpoint", "2026-03-03T00:00:00Z", "endpointId", "we_fixture_2")))
                    .containsEntry("status", "enabled").containsEntry("url_host", "hooks.example.com");
        }

        @Test
        void endpointsByStatusThen() {
            assertThat(ids(call("list_endpoints", "2026-03-03T00:00:00Z", "status", "enabled")))
                    .containsExactly("sql:webhook_endpoint:we_fixture_2");
            assertThat(ids(call("list_endpoints", "2026-03-06T00:00:00Z", "status", "disabled")))
                    .containsExactly("sql:webhook_endpoint:we_fixture_1");
            assertThat(ids(call("list_endpoints", "2026-03-03T00:00:00Z"))).containsExactly(
                    "sql:webhook_endpoint:we_fixture_2", "sql:webhook_endpoint:we_fixture_1");
        }

        @Test
        void anEventOnceItOccurred() {
            assertThat(call("get_event", "2026-03-02T10:00:00Z", "eventId", "evt_fixture_1").records()).isEmpty();
            assertThat(only(call("get_event", "2026-03-02T11:00:00Z", "eventId", "evt_fixture_1")))
                    .containsEntry(EVIDENCE, "sql:event:evt_fixture_1");
        }

        @Test
        void aDeliveryFromItsAttemptsByThen() {
            Map<String, Object> between = only(call("get_delivery", "2026-03-02T10:10:00Z", "deliveryId",
                    "whd_fixture_1"));
            assertThat(between).containsEntry(EVIDENCE, "sql:webhook_delivery:whd_fixture_1")
                    .containsEntry("attempt_count", 2L).containsEntry("status", "retrying")
                    .containsEntry("last_attempt_at", "2026-03-02T10:05:00Z")
                    .containsEntry("next_attempt_at", "2026-03-02T10:20:00Z").containsEntry("delivered_at", null)
                    .containsEntry("terminal_reason", null);
            assertThat(only(call("get_delivery", "2026-03-02T10:00:06Z", "deliveryId", "whd_fixture_1")))
                    .containsEntry("attempt_count", 0L).containsEntry("status", "pending");
            assertThat(only(call("get_delivery", "2026-03-02T10:30:00Z", "deliveryId", "whd_fixture_1")))
                    .containsEntry("attempt_count", 3L).containsEntry("status", "delivered")
                    .containsEntry("delivered_at", "2026-03-02T10:20:00Z").containsEntry("next_attempt_at", null)
                    .containsEntry("terminal_reason", "delivered");
        }

        @Test
        void aDeliveryGivenUpHasItsReasonOnlyOnceItWas() {
            assertThat(only(call("get_delivery", "2026-02-20T00:30:00Z", "deliveryId", "whd_fixture_old")))
                    .containsEntry("status", "retrying").containsEntry("attempt_count", 1L)
                    .containsEntry("next_attempt_at", "2026-02-20T01:00:00Z").containsEntry("terminal_reason", null);
            assertThat(only(call("get_delivery", "2026-02-21T00:00:00Z", "deliveryId", "whd_fixture_old")))
                    .containsEntry("status", "exhausted").containsEntry("attempt_count", 2L)
                    .containsEntry("next_attempt_at", null).containsEntry("terminal_reason", "max_attempts");
        }

        @Test
        void aDeliveryOfAnotherAccountIsNotReturned() {
            assertThat(call("get_delivery", "2026-03-02T10:30:00Z", "accountId", "acct_fixture_b",
                    "deliveryId", "whd_fixture_1").records()).isEmpty();
        }
    }

    // ---- get_runtime_state ----

    @Nested
    class Runtime {

        @Test
        void aRequestOlderThanTheRetentionOfThePlanThen() {
            assertThat(call("get_request", "2026-03-02T00:00:00Z", "requestId", "req_fixture_old_1").records())
                    .as("basic keeps 7 days; the move to pro came later").isEmpty();
            assertThat(only(call("get_request", "2026-03-06T00:00:00Z", "requestId", "req_fixture_old_1")))
                    .as("pro keeps 30 days").containsEntry(EVIDENCE, "runtime:req:req_fixture_old_1");
        }

        @Test
        void aLogAlreadyGoneAtTheRunsTimeIsNotReturned() {
            assertThat(callWithClock("get_request", "2026-03-06T00:00:00Z", "2026-03-30T00:00:00Z",
                    "requestId", "req_fixture_old_1").records())
                    .as("within 30 days of the tool's time, but not of the run's").isEmpty();
        }

        @Test
        void anEarlierTimeKeepsItsOwnPlansRetention() {
            assertThat(callWithClock("get_request", "2026-03-02T00:00:00Z", "2026-03-06T00:00:00Z",
                    "requestId", "req_fixture_old_1").records())
                    .as("basic's 7 days at the tool's time, though pro's 30 at the run's would keep it").isEmpty();
            assertThat(only(callWithClock("get_request", "2026-03-02T00:00:00Z", "2026-03-06T00:00:00Z",
                    "requestId", "req_fixture_mid_1")))
                    .as("within basic's 7 days of the tool's time and pro's 30 of the run's")
                    .containsEntry(EVIDENCE, "runtime:req:req_fixture_mid_1");
        }

        @Test
        void aLaterPlanWithoutARetentionFailsNamingIt() {
            assertThat(only(call("get_request", "2026-03-05T00:00:00Z", "accountId", "acct_fixture_d",
                    "requestId", "req_fixture_d_1"))).containsEntry(EVIDENCE, "runtime:req:req_fixture_d_1");
            assertThatThrownBy(() -> callWithClock("get_request", "2026-03-05T00:00:00Z", "2026-03-12T00:00:00Z",
                    "accountId", "acct_fixture_d", "requestId", "req_fixture_d_1"))
                    .isInstanceOfSatisfying(ToolCallFailure.class,
                            e -> assertThat(e.kind()).isEqualTo(ToolFailureKind.TOOL_ERROR))
                    .hasMessageContaining("enterprise").hasMessageContaining(RetentionPeriods.SETTING);
        }

        @Test
        void usageAndDeliveryAttemptsFollowTheRetentionToo() {
            String old = "runtime:usage:acct_fixture_a:production:2026-02-20T09";
            assertThat(ids(call("get_usage", "2026-03-02T11:00:00Z", "from", "2026-02-01T00:00:00Z")))
                    .as("basic keeps 7 days").doesNotContain(old);
            assertThat(ids(call("get_usage", "2026-03-06T00:00:00Z", "from", "2026-02-01T00:00:00Z")))
                    .as("pro keeps 30 days").contains(old);
            assertThat(call("get_delivery_timeline", "2026-03-02T00:00:00Z", "deliveryId", "whd_fixture_old")
                    .records()).isEmpty();
            assertThat(ids(call("get_delivery_timeline", "2026-03-06T00:00:00Z", "deliveryId", "whd_fixture_old")))
                    .containsExactly("runtime:attempt:att_fixture_old_1", "runtime:attempt:att_fixture_old_2");
            assertThat(ids(callWithClock("get_usage", "2026-03-06T00:00:00Z", "2026-03-30T00:00:00Z",
                    "from", "2026-02-01T00:00:00Z"))).doesNotContain(old);
        }

        @Test
        void aRequestNotYetCompletedHasNoKnownResponse() {
            assertThat(only(call("get_request", "2026-03-02T10:00:00Z", "requestId", "req_fixture_1")))
                    .containsEntry("http_status", NOT_KNOWN).containsEntry("completed_at", null)
                    .containsEntry("response_object_id", NOT_KNOWN).containsEntry("request_details", NOT_KNOWN);
            assertThat(only(call("get_request", "2026-03-02T10:01:00Z", "requestId", "req_fixture_1")))
                    .containsEntry("http_status", 200).containsEntry("response_object_id", "pay_fixture_1")
                    .containsEntry("request_details", Map.of("idempotent", false));
        }

        @Test
        void fiftyOneRequestsAreCutToTheFiftyNewest() {
            DataToolResult result = call("list_requests", "2026-03-02T10:00:00Z", "to", "2026-03-02T09:55:00Z");
            assertThat(result.records()).hasSize(50);
            assertThat(result.truncated()).isTrue();
            assertThat(result.evidenceIds().getFirst()).isEqualTo("runtime:req:req_fixture_w50");
            assertThat(result.evidenceIds().getLast()).isEqualTo("runtime:req:req_fixture_w01");
        }

        @Test
        void exactlyFiftyRequestsAreNotCut() {
            DataToolResult result = call("list_requests", "2026-03-02T10:00:00Z", "from", "2026-03-02T09:01:00Z",
                    "to", "2026-03-02T09:55:00Z");
            assertThat(result.records()).hasSize(50);
            assertThat(result.truncated()).isFalse();
        }

        @Test
        void requestsFiltered() {
            String at = "2026-03-02T10:00:00Z";
            List<String> failed = List.of("runtime:req:req_fixture_w45", "runtime:req:req_fixture_w35",
                    "runtime:req:req_fixture_w25", "runtime:req:req_fixture_w15", "runtime:req:req_fixture_w05");
            assertThat(ids(call("list_requests", at, "failedOnly", true))).isEqualTo(failed);
            assertThat(ids(call("list_requests", at, "httpStatus", 500))).isEqualTo(failed);
            assertThat(ids(call("list_requests", at, "errorCode", "internal_error"))).isEqualTo(failed);
            assertThat(call("list_requests", at, "route", "/v1/refunds").records()).isEmpty();
            assertThat(call("list_requests", at, "failedOnly", false).records()).hasSize(50);
            assertThat(ids(call("list_requests", at, "route", "/v1/payments", "from", "2026-03-02T09:58:00Z")))
                    .as("a request still running shows").contains("runtime:req:req_fixture_2");

            String later = "2026-03-02T10:01:00Z";
            for (Object[] filter : List.of(new Object[] {"failedOnly", true}, new Object[] {"httpStatus", 500},
                    new Object[] {"errorCode", "internal_error"})) {
                assertThat(ids(call("list_requests", later, filter))).as("once it failed").first()
                        .isEqualTo("runtime:req:req_fixture_2");
            }
        }

        @Test
        void aWindowEndingAfterTheToolsTimeIsRefused() {
            assertThatThrownBy(() -> call("list_requests", "2026-03-02T10:00:00Z", "to", "2026-03-02T10:00:01Z"))
                    .isInstanceOfSatisfying(ToolCallFailure.class,
                            e -> assertThat(e.kind()).isEqualTo(ToolFailureKind.INVALID_ARGUMENTS))
                    .hasMessage("to cannot be after the tool's time, 2026-03-02T10:00:00Z.");
            assertThatThrownBy(() -> call("get_usage", "2026-03-02T10:00:00Z", "from", "2026-03-02T09:00:00Z",
                    "to", "2026-03-02T09:00:00Z"))
                    .isInstanceOfSatisfying(ToolCallFailure.class,
                            e -> assertThat(e.kind()).isEqualTo(ToolFailureKind.INVALID_ARGUMENTS))
                    .hasMessageStartingWith("from must be before to");
        }

        @Test
        void aPlanWithoutARetentionFailsNamingTheSetting() {
            assertThatThrownBy(() -> call("list_requests", "2026-03-02T10:00:00Z", "accountId", "acct_fixture_c"))
                    .isInstanceOfSatisfying(ToolCallFailure.class,
                            e -> assertThat(e.kind()).isEqualTo(ToolFailureKind.TOOL_ERROR))
                    .hasMessageContaining("enterprise").hasMessageContaining(RetentionPeriods.SETTING);
        }

        @Test
        void aDeliverysAttemptsInTimeOrder() {
            DataToolResult result = call("get_delivery_timeline", "2026-03-02T10:10:00Z", "deliveryId",
                    "whd_fixture_1");
            assertThat(ids(result)).containsExactly("runtime:attempt:att_fixture_1", "runtime:attempt:att_fixture_2");
            assertThat(result.records().getFirst()).containsEntry("verification_details", Map.of("verified", true));
            assertThat(call("get_delivery_timeline", "2026-03-02T10:30:00Z", "accountId", "acct_fixture_b",
                    "deliveryId", "whd_fixture_1").records()).isEmpty();
        }

        @Test
        void usageBucketsThatHadEnded() {
            assertThat(ids(call("get_usage", "2026-03-02T10:30:00Z")))
                    .containsExactly("runtime:usage:acct_fixture_a:production:2026-03-02T09");
            assertThat(ids(call("get_usage", "2026-03-02T11:00:00Z"))).containsExactly(
                    "runtime:usage:acct_fixture_a:production:2026-03-02T10",
                    "runtime:usage:acct_fixture_a:production:2026-03-02T09");
        }

        @Test
        void anIncidentIdentifiedButNotYetResolved() {
            Map<String, Object> open = only(callBare("get_service_status", "2026-03-02T10:00:00Z"));
            assertThat(open).containsEntry(EVIDENCE, "runtime:incident:inc_fixture_1")
                    .containsEntry("status", "identified").containsEntry("identified_at", "2026-03-02T08:30:00Z")
                    .containsEntry("resolved_at", null);
            assertThat((List<?>) open.get("timeline")).hasSize(2);
            assertThat(only(callBare("get_service_status", "2026-03-02T13:00:00Z")))
                    .containsEntry("status", "resolved").containsEntry("resolved_at", "2026-03-02T12:00:00Z");
        }

        @Test
        void incidentsByIdServiceAndRegion() {
            assertThat(ids(callBare("get_service_status", "2026-03-02T10:00:00Z", "incidentId", "inc_fixture_2")))
                    .as("an id needs no window").containsExactly("runtime:incident:inc_fixture_2");
            assertThat(callBare("get_service_status", "2026-03-02T10:00:00Z", "region", "us").records()).isEmpty();
            assertThat(callBare("get_service_status", "2026-03-02T10:00:00Z", "service", "webhooks").records())
                    .isEmpty();
            assertThat(callBare("get_service_status", "2026-03-02T07:00:00Z").records())
                    .as("not started yet").isEmpty();
        }
    }

}
