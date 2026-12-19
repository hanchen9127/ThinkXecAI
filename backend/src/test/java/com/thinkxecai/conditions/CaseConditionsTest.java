package com.thinkxecai.conditions;

import com.thinkxecai.datatool.ConditionField;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Scenarios of "A new value for a field is a correction", "A changed scope field clears the ids not repeated" and "Ids
 * add up per kind".
 */
class CaseConditionsTest {

    private final ConditionFields fields = ConditionFields.forAgent(ConditionFieldsTest.PACK);

    private final CaseConditions sandboxWithPayment = CaseConditions.none()
            .merge(given(Map.of("accountId", "acct_7", "environment", "sandbox"), Map.of("paymentId", List.of("pay_A1"))),
                    fields)
            .conditions();

    // Scenario: The environment is corrected
    @Test
    void anotherValueIsACorrectionFromTheOldOne() {
        CaseConditions.Merge merge = sandboxWithPayment.merge(given(Map.of("environment", "production"), Map.of()),
                fields);

        assertThat(merge.conditions().values()).containsEntry("environment", "production");
        assertThat(merge.changes()).first().isEqualTo(
                ConditionChange.set("environment", ConditionField.Kind.SCOPE, "production", "sandbox"));
    }

    // Scenario: A repeated value records nothing
    @Test
    void theSameValueAgainRecordsNothing() {
        CaseConditions.Merge merge = sandboxWithPayment.merge(given(Map.of("accountId", "acct_7"),
                Map.of("paymentId", List.of("pay_A1"))), fields);

        assertThat(merge.changes()).isEmpty();
        assertThat(merge.conditions()).isEqualTo(sandboxWithPayment);
    }

    // Scenario: A new environment clears an old payment id
    @Test
    void aChangedScopeFieldClearsTheIdsNotRepeated() {
        CaseConditions.Merge merge = sandboxWithPayment.merge(given(Map.of("environment", "production"), Map.of()),
                fields);

        assertThat(ConditionReading.of(merge).scopeChanged()).isTrue();
        assertThat(ConditionReading.of(merge).cleared()).containsExactly(ConditionChange.clear("paymentId", "pay_A1"));
        assertThat(merge.conditions().ids()).isEmpty();
    }

    // Scenario: A repeated id is kept
    @Test
    void anIdRepeatedWithTheChangeIsKept() {
        CaseConditions.Merge merge = sandboxWithPayment.merge(given(Map.of("environment", "production"),
                Map.of("paymentId", List.of("pay_A1", "pay_B2"))), fields);

        assertThat(ConditionReading.of(merge).cleared()).isEmpty();
        assertThat(merge.conditions().ids()).isEqualTo(Map.of("paymentId", Set.of("pay_A1", "pay_B2")));
        assertThat(merge.changes()).containsExactly(
                ConditionChange.set("environment", ConditionField.Kind.SCOPE, "production", "sandbox"),
                ConditionChange.set("paymentId", ConditionField.Kind.ID, "pay_B2", null));
    }

    // Scenario: A first account clears nothing
    @Test
    void aScopeFieldWithoutAValueBeforeClearsNothing() {
        CaseConditions withPayment = CaseConditions.none()
                .merge(given(Map.of(), Map.of("paymentId", List.of("pay_A1"))), fields).conditions();

        CaseConditions.Merge merge = withPayment.merge(given(Map.of("accountId", "acct_7"), Map.of()), fields);

        assertThat(ConditionReading.of(merge).scopeChanged()).isFalse();
        assertThat(merge.conditions().ids()).isEqualTo(Map.of("paymentId", Set.of("pay_A1")));
    }

    @Test
    void aChangedPlainValueClearsNothing() {
        CaseConditions withTime = sandboxWithPayment.merge(given(Map.of("asOf", "2026-03-01"), Map.of()), fields)
                .conditions();

        CaseConditions.Merge merge = withTime.merge(given(Map.of("asOf", "2026-03-02", "apiVersion", "2025-01"),
                Map.of()), fields);

        assertThat(merge.changes()).containsExactly(
                ConditionChange.set("asOf", ConditionField.Kind.VALUE, "2026-03-02", "2026-03-01"),
                ConditionChange.set("apiVersion", ConditionField.Kind.VALUE, "2025-01", null));
        assertThat(merge.conditions().ids()).containsKey("paymentId");
    }

    // Scenario: Two payment ids
    @Test
    void idsAddUpPerKindInOrder() {
        CaseConditions first = CaseConditions.none()
                .merge(given(Map.of(), Map.of("paymentId", List.of("pay_A1"))), fields).conditions();

        CaseConditions second = first.merge(given(Map.of(), Map.of("paymentId", List.of("pay_B2"))), fields)
                .conditions();

        assertThat(second.ids().get("paymentId")).containsExactly("pay_A1", "pay_B2");
    }

    @Test
    void replayingTheChangesGivesTheSameConditions() {
        CaseConditions.Merge first = CaseConditions.none().merge(given(Map.of("accountId", "acct_7",
                "environment", "sandbox"), Map.of("paymentId", List.of("pay_A1"))), fields);
        CaseConditions.Merge second = first.conditions().merge(given(Map.of("environment", "production"),
                Map.of("paymentId", List.of("pay_B2"))), fields);

        List<ConditionChange> log = new ArrayList<>(first.changes());
        log.addAll(second.changes());

        assertThat(CaseConditions.replay(log)).isEqualTo(second.conditions());
        assertThat(second.conditions().values().keySet()).containsExactly("accountId", "environment");
    }

    @Test
    void onlyAnIdCanBeCleared() {
        ConditionChange clearValue = new ConditionChange("asOf", ConditionField.Kind.VALUE, "2026-03-01",
                ConditionChange.Action.CLEAR, null);

        assertThatThrownBy(() -> CaseConditions.none().apply(List.of(clearValue)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("asOf");
    }

    private static ConditionFields.Extracted given(Map<String, String> values, Map<String, List<String>> ids) {
        return new ConditionFields.Extracted(values, ids, List.of());
    }

}
