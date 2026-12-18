package com.thinkxecai.datatool.payment;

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

    public static final String NAME = "payment_platform";

    private final List<DataTool> tools;

    public PaymentPlatformPack(PlatformDatabase db, RetentionPeriods retention) {
        List<DataTool> all = new ArrayList<>();
        all.addAll(AccountTools.tools(db));
        all.addAll(PaymentTools.tools(db));
        all.addAll(WebhookTools.tools(db));
        all.addAll(RuntimeTools.tools(db, retention));
        this.tools = List.copyOf(all);
    }

    @Override
    public String name() {
        return NAME;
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

}
