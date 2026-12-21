package com.thinkxecai.conditions;

import com.thinkxecai.datatool.ConditionField;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Scenarios of "The run starts with the case conditions" (case-conditions spec): the block the system message holds. */
class ConditionInstructionsTest {

    private static final ConditionChange SANDBOX = ConditionChange.set("environment", ConditionField.Kind.SCOPE,
            "sandbox", null);
    private static final ConditionChange PAYMENT = ConditionChange.set("paymentId", ConditionField.Kind.ID,
            "pay_1", null);

    // Scenario: Nothing given yet
    @Test
    void withNothingGivenItSaysSo() {
        assertThat(ConditionInstructions.block(new ConditionReading(CaseConditions.none(), List.of(), false), List.of()))
                .isEqualTo(ConditionInstructions.NONE);
    }

    // Scenario: The conditions so far
    @Test
    void itListsTheValuesThenTheIdsByKind() {
        assertThat(block(List.of(SANDBOX, PAYMENT), List.of()))
                .isEqualTo("Case conditions:\n- environment: sandbox\n- paymentId: pay_1");
    }

    // Scenario: A changed scope clears the ids and the model queries again
    @Test
    void aScopeCorrectionIsMarkedWithTheClearedIdsAndTheInstructionToQueryAgain() {
        List<ConditionChange> message = List.of(
                ConditionChange.set("environment", ConditionField.Kind.SCOPE, "production", "sandbox"),
                ConditionChange.clear("paymentId", "pay_1"));

        assertThat(block(List.of(SANDBOX, PAYMENT), message)).isEqualTo("""
                Case conditions:
                - environment: production (corrected from sandbox)
                Cleared by this message: paymentId pay_1.
                """ + ConditionInstructions.QUERY_AGAIN);
    }

    // Scenario: A corrected plain value clears nothing
    @Test
    void aCorrectedPlainValueIsMarkedButAsksForNoNewQueries() {
        List<ConditionChange> earlier = List.of(ConditionChange.set("asOf", ConditionField.Kind.VALUE,
                "2026-03-01T00:00:00Z", null));
        List<ConditionChange> message = List.of(ConditionChange.set("asOf", ConditionField.Kind.VALUE,
                "2026-03-02T00:00:00Z", "2026-03-01T00:00:00Z"));

        assertThat(block(earlier, message))
                .isEqualTo("Case conditions:\n- asOf: 2026-03-02T00:00:00Z (corrected from 2026-03-01T00:00:00Z)");
    }

    // Scenarios: The account and environment are missing; Nothing waits
    @Test
    void theFieldsRecordToolsWaitForFollowTheConditionsAndNothingIsSaidWhenNoneDoes() {
        ConditionReading none = new ConditionReading(CaseConditions.none(), List.of(), false);

        assertThat(ConditionInstructions.block(none, List.of("accountId", "environment"))).isEqualTo("""
                Case conditions: none given yet.
                More tools to look up records are offered once a new message from the user states: accountId, \
                environment. Only if the question needs records, ask for them with ask_user, even if an earlier \
                message gave them.""");
        assertThat(ConditionInstructions.block(none, List.of())).isEqualTo(ConditionInstructions.NONE);
    }

    private static String block(List<ConditionChange> earlier, List<ConditionChange> message) {
        List<ConditionChange> all = new ArrayList<>(earlier);
        all.addAll(message);
        return ConditionInstructions.block(new ConditionReading(CaseConditions.replay(all), message, false), List.of());
    }

}
