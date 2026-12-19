package com.thinkxecai.conditions;

import java.util.List;

/**
 * What a run gets from reading its message (ADR 096 §5, §6): the conditions it starts with and what this message
 * changed, or, when the extraction failed, the conditions so far and no change.
 */
public record ConditionReading(CaseConditions conditions, List<ConditionChange> changes, boolean failed) {

    public ConditionReading {
        changes = List.copyOf(changes);
    }

    public static ConditionReading of(CaseConditions.Merge merge) {
        return new ConditionReading(merge.conditions(), merge.changes(), false);
    }

    public static ConditionReading failed(CaseConditions conditions) {
        return new ConditionReading(conditions, List.of(), true);
    }

    public boolean scopeChanged() {
        return changes.stream().anyMatch(ConditionChange::changesScope);
    }

    /** The ids this message cleared. */
    public List<ConditionChange> cleared() {
        return changes.stream().filter(change -> change.action() == ConditionChange.Action.CLEAR).toList();
    }

}
