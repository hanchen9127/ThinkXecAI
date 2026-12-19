package com.thinkxecai.datatool.payment;

import com.thinkxecai.datatool.ConditionField;
import com.thinkxecai.datatool.DataTool;
import com.thinkxecai.datatool.DataToolPack;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * The pack {@code payment_platform} (ADR 092, 094): twenty typed, read-only lookups over the records in the schema
 * {@code payment_platform}, in four groups, each at a time no later than the run's.
 */
@Component
public class PaymentPlatformPack implements DataToolPack {

    private static final List<ConditionField> CONDITION_FIELDS = List.of(
            ConditionField.scope(PlatformTool.ACCOUNT, "The account, for example acct_123."),
            ConditionField.scope(PlatformTool.ENVIRONMENT, "The account's environment.", PlatformTool.ENVIRONMENTS),
            ConditionField.id("customerId", "A customer, for example cus_123."),
            ConditionField.id("paymentId", "A payment, for example pay_123."),
            ConditionField.id("refundId", "A refund, for example re_123."),
            ConditionField.id("subscriptionId", "A subscription, for example sub_123."),
            ConditionField.id("invoiceId", "An invoice, for example in_123."),
            ConditionField.id("endpointId", "A webhook endpoint, for example we_123."),
            ConditionField.id("deliveryId", "A webhook delivery, for example whd_123."),
            ConditionField.id("eventId", "An event, for example evt_123."),
            ConditionField.id("requestId", "An API request, for example req_123."));

    private final List<DataTool> tools;

    PaymentPlatformPack(PlatformDatabase db, RetentionPeriods retention) {
        List<DataTool> all = new ArrayList<>();
        all.addAll(AccountTools.tools(db));
        all.addAll(PaymentTools.tools(db));
        all.addAll(WebhookTools.tools(db));
        all.addAll(RuntimeTools.tools(db, retention));
        this.tools = List.copyOf(all);
    }

    @Override
    public String name() {
        return "payment_platform";
    }

    @Override
    public String label() {
        return "Payment platform";
    }

    @Override
    public String description() {
        return "Read-only lookups of a payment platform's accounts, payments, webhooks and runtime logs, as they were"
                + " at a given time.";
    }

    @Override
    public List<DataTool> tools() {
        return tools;
    }

    /**
     * The account and environment bound every id (ADR 096 §1), so changing either clears the ids not repeated. The
     * service status is not scoped to an account, so its incident id is not a condition.
     */
    @Override
    public List<ConditionField> conditionFields() {
        return CONDITION_FIELDS;
    }

}
