package com.thinkxecai.datatool.payment;

import static com.thinkxecai.datatool.payment.PlatformDatabase.NOT_KNOWN;
import static com.thinkxecai.datatool.payment.PlatformDatabase.known;
import static com.thinkxecai.datatool.payment.PlatformDatabase.until;

import com.thinkxecai.datatool.DataTool;
import com.thinkxecai.datatool.DataToolArguments;
import com.thinkxecai.datatool.DataToolParameter;
import com.thinkxecai.datatool.DataToolResult;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

/** The group {@code query_payments}: payments, refunds, subscriptions, invoices and customers. */
final class PaymentTools {

    static final String GROUP = "query_payments";

    /** When a payment reached its stored status: its terminal time, or its last update while it is not terminal. */
    private static final String PAYMENT_SETTLED = "COALESCE(p.terminal_at, p.succeeded_at, p.updated_at) <= :t";

    private static final String PAYMENT = "SELECT 'sql:payment:' || p.payment_id AS \"evidenceId\", p.payment_id,"
            + " p.environment, p.customer_id, p.amount, p.currency,"
            + " CASE WHEN " + PAYMENT_SETTLED + " THEN p.status ELSE '" + NOT_KNOWN + "' END AS status,"
            + " p.api_version, p.payment_method_profile_id,"
            + " CASE WHEN " + PAYMENT_SETTLED + " THEN p.failure_code END AS failure_code,"
            + " CASE WHEN " + PAYMENT_SETTLED + " THEN p.failure_category END AS failure_category,"
            + " p.created_by_request_id, p.created_at, "
            + known("p.updated_at", "updated_at", "p.updated_at > :t") + ", "
            + until("p.succeeded_at", "succeeded_at") + ", " + until("p.terminal_at", "terminal_at")
            + " FROM payment_platform.payment p"
            + " WHERE p.account_id = :a AND p.environment = :e AND p.created_at <= :t";

    private static final String GET_PAYMENT = PAYMENT + " AND p.payment_id = :id";

    private static final String LIST_PAYMENTS = "SELECT * FROM (" + PAYMENT
            + " AND p.created_at >= :from AND p.created_at <= :to"
            + " AND (CAST(:customer AS text) IS NULL OR p.customer_id = :customer)) x"
            + " WHERE (CAST(:status AS text) IS NULL OR x.status = :status)"
            + " ORDER BY x.created_at DESC, x.payment_id DESC LIMIT :lim";

    /** When a refund reached its stored status: its completion, or its last update when it has none. */
    private static final String REFUND_SETTLED = "(r.completed_at <= :t OR (r.completed_at IS NULL AND r.updated_at <= :t))";

    private static final String REFUND = "SELECT 'sql:refund:' || r.refund_id AS \"evidenceId\", r.refund_id,"
            + " r.payment_id, r.amount, r.currency,"
            + " CASE WHEN " + REFUND_SETTLED + " THEN r.status WHEN r.completed_at > :t OR r.status = 'pending'"
            + " THEN 'pending' ELSE '" + NOT_KNOWN + "' END AS status, r.mode,"
            + " CASE WHEN " + REFUND_SETTLED + " THEN r.failure_code END AS failure_code,"
            + " r.created_by_request_id, r.created_at, "
            + known("r.updated_at", "updated_at", "r.updated_at > :t") + ", " + until("r.completed_at", "completed_at")
            + " FROM payment_platform.refund r WHERE r.account_id = :a AND r.environment = :e"
            + " AND r.created_at <= :t AND r.refund_id = :id";

    private static final String SUBSCRIPTION_LATER = "s.updated_at > :t";

    private static final String SUBSCRIPTION = "SELECT 'sql:subscription:' || s.subscription_id AS \"evidenceId\","
            + " s.subscription_id, s.customer_id,"
            + " CASE WHEN s.canceled_at <= :t THEN 'canceled' WHEN s.updated_at <= :t THEN s.status"
            + " WHEN s.trial_end_at > :t THEN 'trialing' ELSE '" + NOT_KNOWN + "' END AS status, "
            + known("s.amount", "amount", SUBSCRIPTION_LATER) + ", s.currency, "
            + known("s.billing_interval", "billing_interval", SUBSCRIPTION_LATER) + ", s.trial_end_at, "
            + known("s.cancel_at_period_end", "cancel_at_period_end", SUBSCRIPTION_LATER) + ", "
            + known("s.current_period_start", "current_period_start",
                    SUBSCRIPTION_LATER + " AND s.current_period_start > :t") + ", "
            + known("s.current_period_end", "current_period_end",
                    SUBSCRIPTION_LATER + " AND s.current_period_start > :t") + ", "
            + "s.created_at, " + known("s.updated_at", "updated_at", SUBSCRIPTION_LATER) + ", "
            + until("s.canceled_at", "canceled_at")
            + " FROM payment_platform.subscription s WHERE s.account_id = :a AND s.environment = :e"
            + " AND s.created_at <= :t AND s.subscription_id = :id";

    /**
     * An invoice exists once its period has ended (it is billed in arrears) or, if earlier, once it was finalized; it
     * is a draft until it is finalized.
     */
    private static final String INVOICE = "SELECT 'sql:invoice:' || i.invoice_id AS \"evidenceId\", i.invoice_id,"
            + " i.subscription_id,"
            + " CASE WHEN i.paid_at <= :t THEN 'paid'"
            + " WHEN i.status IN ('paid', 'open') AND i.finalized_at <= :t THEN 'open'"
            + " WHEN i.finalized_at IS NULL OR i.finalized_at > :t THEN 'draft'"
            + " ELSE '" + NOT_KNOWN + "' END AS status, i.amount_due, "
            + known("i.amount_paid", "amount_paid", "i.status = 'paid' AND (i.paid_at IS NULL OR i.paid_at > :t)")
            + ", i.currency, i.period_start, i.period_end, "
            + until("i.finalized_at", "finalized_at") + ", " + until("i.paid_at", "paid_at")
            + " FROM payment_platform.invoice i WHERE i.account_id = :a AND i.environment = :e"
            + " AND LEAST(i.period_end, i.finalized_at) <= :t AND i.invoice_id = :id";

    private static final String INVOICE_ATTEMPTS = "SELECT 'sql:invoice_attempt:' || x.invoice_id || ':' ||"
            + " x.attempt_number AS \"evidenceId\", x.invoice_id, x.attempt_number, x.payment_id, x.scheduled_at,"
            + " x.executed_at, x.outcome FROM payment_platform.invoice_payment_attempt x"
            + " WHERE x.invoice_id = :id AND x.executed_at <= :t"
            + " ORDER BY x.executed_at DESC, x.attempt_number DESC LIMIT :lim";

    private static final String CUSTOMER_LATER = "c.updated_at > :t";

    private static final String CUSTOMER = "SELECT 'sql:customer:' || c.customer_id AS \"evidenceId\", c.customer_id, "
            + known("c.email", "email", CUSTOMER_LATER) + ", " + known("c.name", "name", CUSTOMER_LATER) + ", "
            + known("c.metadata", "metadata", CUSTOMER_LATER) + ","
            + " CASE WHEN c.deleted_at <= :t THEN 'deleted' WHEN c.status = 'active' OR c.deleted_at > :t"
            + " THEN 'active' ELSE '" + NOT_KNOWN + "' END AS status, c.created_at, "
            + known("c.updated_at", "updated_at", CUSTOMER_LATER) + ", " + until("c.deleted_at", "deleted_at")
            + " FROM payment_platform.customer c"
            + " WHERE c.account_id = :a AND c.environment = :e AND c.created_at <= :t";

    private static final String GET_CUSTOMER = CUSTOMER + " AND c.customer_id = :id";

    /** An email matches only when it was the customer's email at the tool's time. */
    private static final String LIST_CUSTOMERS = "SELECT * FROM (" + CUSTOMER
            + " AND (CAST(:email AS text) IS NULL OR (lower(c.email) = lower(:email) AND c.updated_at <= :t))) x"
            + " WHERE (CAST(:status AS text) IS NULL OR x.status = :status)"
            + " ORDER BY x.created_at DESC, x.customer_id DESC LIMIT :lim";

    private PaymentTools() {
    }

    static List<DataTool> tools(PlatformDatabase db) {
        return List.of(
                PlatformTool.scoped("get_payment", GROUP,
                        "A payment at the tool's time: amount, customer, status, failure, and when it settled.",
                        List.of(id("paymentId", "The payment, for example pay_123.")),
                        (arguments, time, now) -> byId(db, GET_PAYMENT, arguments, time, "paymentId")),
                PlatformTool.scoped("list_payments", GROUP,
                        "The account's payments created in a window, newest first.",
                        List.of(DataToolParameter.optionalEnum("status",
                                        List.of("requires_action", "processing", "succeeded", "failed", "canceled"),
                                        "Only payments with this status at the tool's time."),
                                DataToolParameter.optional("customerId", DataToolParameter.Type.ID,
                                        "Only this customer's payments."),
                                PlatformTool.FROM_PARAMETER, PlatformTool.TO_PARAMETER),
                        (arguments, time, now) -> {
                            MapSqlParameterSource params = PlatformTool.scope(arguments, time);
                            PlatformTool.optionalText(params, "status", arguments, "status");
                            PlatformTool.optionalText(params, "customer", arguments, "customerId");
                            PlatformTool.window(params, arguments, time);
                            return DataToolResult.capped(db.read(reader -> reader.rows(LIST_PAYMENTS, params)));
                        }),
                PlatformTool.scoped("get_refund", GROUP,
                        "A refund at the tool's time: its payment, amount, mode, status and completion.",
                        List.of(id("refundId", "The refund, for example re_123.")),
                        (arguments, time, now) -> byId(db, REFUND, arguments, time, "refundId")),
                PlatformTool.scoped("get_subscription", GROUP,
                        "A subscription at the tool's time: its customer, status, price, trial and current period.",
                        List.of(id("subscriptionId", "The subscription, for example sub_123.")),
                        (arguments, time, now) -> byId(db, SUBSCRIPTION, arguments, time, "subscriptionId")),
                PlatformTool.scoped("get_invoice_timeline", GROUP,
                        "An invoice at the tool's time, then its payment attempts made by then, in time order.",
                        List.of(id("invoiceId", "The invoice, for example in_123.")),
                        (arguments, time, now) -> invoiceTimeline(db, arguments, time)),
                PlatformTool.scoped("get_customer", GROUP,
                        "A customer at the tool's time: email, name, metadata and status.",
                        List.of(id("customerId", "The customer, for example cus_123.")),
                        (arguments, time, now) -> byId(db, GET_CUSTOMER, arguments, time, "customerId")),
                PlatformTool.scoped("list_customers", GROUP,
                        "The account's customers in the environment, newest first.",
                        List.of(DataToolParameter.optional("email", DataToolParameter.Type.TEXT,
                                        "Only the customer with this email, ignoring case."),
                                DataToolParameter.optionalEnum("status", List.of("active", "deleted"),
                                        "Only customers with this status at the tool's time.")),
                        (arguments, time, now) -> {
                            MapSqlParameterSource params = PlatformTool.scope(arguments, time);
                            PlatformTool.optionalText(params, "email", arguments, "email");
                            PlatformTool.optionalText(params, "status", arguments, "status");
                            return DataToolResult.capped(db.read(reader -> reader.rows(LIST_CUSTOMERS, params)));
                        }));
    }

    static DataToolParameter id(String name, String description) {
        return DataToolParameter.required(name, DataToolParameter.Type.ID, description);
    }

    /** The one record of {@code sql} whose id is the argument {@code idName}, bound as {@code :id}. */
    static DataToolResult byId(PlatformDatabase db, String sql, DataToolArguments arguments, OffsetDateTime time,
                               String idName) {
        MapSqlParameterSource params = PlatformTool.scope(arguments, time);
        PlatformDatabase.text(params, "id", arguments.text(idName));
        return PlatformTool.single(db.read(reader -> reader.rows(sql, params)));
    }

    private static DataToolResult invoiceTimeline(PlatformDatabase db, DataToolArguments arguments,
                                                  OffsetDateTime time) {
        MapSqlParameterSource params = PlatformTool.scope(arguments, time);
        PlatformDatabase.text(params, "id", arguments.text("invoiceId"));
        int attemptCap = DataToolResult.ROW_CAP - 1;
        params.addValue("lim", attemptCap + 1);
        return db.read(reader -> {
            List<Map<String, Object>> invoice = reader.rows(INVOICE, params);
            if (invoice.isEmpty()) {
                return DataToolResult.of(List.of());
            }
            DataToolResult attempts = PlatformTool.inTimeOrder(reader.rows(INVOICE_ATTEMPTS, params), attemptCap);
            List<Map<String, Object>> records = new ArrayList<>(invoice);
            records.addAll(attempts.records());
            return new DataToolResult(records, attempts.truncated());
        });
    }

}
