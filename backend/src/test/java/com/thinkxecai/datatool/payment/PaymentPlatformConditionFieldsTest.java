package com.thinkxecai.datatool.payment;

import com.thinkxecai.datatool.ConditionField;
import com.thinkxecai.datatool.DataToolParameter;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** Scenarios of "The payment platform pack's condition fields". */
class PaymentPlatformConditionFieldsTest {

    private final PaymentPlatformPack pack =
            new PaymentPlatformPack(mock(PlatformDatabase.class), mock(RetentionPeriods.class));

    @Test
    void theAccountAndEnvironmentAreScopeFieldsAndTheIdKindsFollow() {
        List<ConditionField> fields = pack.conditionFields();

        assertThat(fields).extracting(ConditionField::name).containsExactly("accountId", "environment", "customerId",
                "paymentId", "refundId", "subscriptionId", "invoiceId", "endpointId", "deliveryId", "eventId",
                "requestId");
        assertThat(fields).filteredOn(field -> field.kind() == ConditionField.Kind.SCOPE)
                .extracting(ConditionField::name).containsExactly("accountId", "environment");
        assertThat(fields.get(1).allowedValues()).containsExactly("sandbox", "production");
        assertThat(fields).allSatisfy(field -> assertThat(field.description()).isNotBlank());
    }

    // Scenario: The names match the tools
    @Test
    void eachFieldIsAnArgumentOfOneOfItsTools() {
        Set<String> arguments = pack.tools().stream()
                .flatMap(tool -> tool.parameters().stream())
                .map(DataToolParameter::name)
                .collect(Collectors.toSet());

        assertThat(pack.conditionFields()).extracting(ConditionField::name).allMatch(arguments::contains);
    }

}
