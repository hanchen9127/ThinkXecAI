package com.thinkxecai.datatool.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.datatool.ConditionField;
import com.thinkxecai.datatool.DataToolPackRegistry;
import com.thinkxecai.datatool.DataToolParameter;
import com.thinkxecai.service.ToolFacadeService;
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

    // Scenarios: An agent with the payment platform pack; No account yet; Only one of the two is known
    @Test
    void onlyTheServiceStatusIsOfferedUntilTheAccountAndEnvironmentAreKnown() {
        DataToolPackRegistry registry = new DataToolPackRegistry(List.of(pack), mock(ToolFacadeService.class),
                new ObjectMapper());

        assertOffer(registry, Set.of(), 1, "accountId", "environment");
        assertOffer(registry, Set.of("accountId", "paymentId"), 1, "environment");
        assertOffer(registry, Set.of("environment"), 1, "accountId");
        assertOffer(registry, Set.of("accountId", "environment"), 20);
    }

    private void assertOffer(DataToolPackRegistry registry, Set<String> known, int tools, String... waitingFor) {
        DataToolPackRegistry.Offer offer = registry.offerFor(List.of(pack.name()), known);
        assertThat(offer.callbacks()).hasSize(tools).extracting(tool -> tool.getToolDefinition().name())
                .contains("get_service_status");
        assertThat(offer.waitingFor()).containsExactly(waitingFor);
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
