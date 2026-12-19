package com.thinkxecai.conditions;

import com.thinkxecai.datatool.ConditionField;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * A session's current case conditions (ADR 096 §3, §4): one value per scope field or plain value, and the ids of each
 * id kind, in the order they were first set. Immutable; built by replaying the change log or by {@link #merge}.
 */
public final class CaseConditions {

    private static final CaseConditions NONE = new CaseConditions(Map.of(), Map.of());

    private final Map<String, String> values;
    private final Map<String, Set<String>> ids;

    private CaseConditions(Map<String, String> values, Map<String, Set<String>> ids) {
        this.values = values;
        this.ids = ids;
    }

    public static CaseConditions none() {
        return NONE;
    }

    /** The conditions after these changes, applied in order to none. */
    public static CaseConditions replay(List<ConditionChange> changes) {
        return NONE.apply(changes);
    }

    /** These conditions with {@code changes} applied in order. */
    public CaseConditions apply(List<ConditionChange> changes) {
        Map<String, String> newValues = new LinkedHashMap<>(values);
        Map<String, Set<String>> newIds = new LinkedHashMap<>();
        ids.forEach((kind, set) -> newIds.put(kind, new LinkedHashSet<>(set)));
        for (ConditionChange change : changes) {
            if (change.kind() == ConditionField.Kind.ID) {
                if (change.action() == ConditionChange.Action.SET) {
                    newIds.computeIfAbsent(change.field(), kind -> new LinkedHashSet<>()).add(change.value());
                } else {
                    Set<String> set = newIds.get(change.field());
                    if (set != null) {
                        set.remove(change.value());
                        if (set.isEmpty()) {
                            newIds.remove(change.field());
                        }
                    }
                }
            } else if (change.action() == ConditionChange.Action.SET) {
                newValues.put(change.field(), change.value());
            } else {
                newValues.remove(change.field());
            }
        }
        Map<String, Set<String>> frozen = new LinkedHashMap<>();
        newIds.forEach((kind, set) -> frozen.put(kind, Collections.unmodifiableSet(set)));
        return new CaseConditions(Collections.unmodifiableMap(newValues), Collections.unmodifiableMap(frozen));
    }

    /**
     * Merges what a message gave (§3): the same value is no change; another value for a scope field or plain value is
     * a correction; a changed scope field (one that had a value) clears every id the message did not give; an id not
     * held yet is added. The changes come in that order: values in field order, clears, then new ids.
     */
    public Merge merge(ConditionFields.Extracted extracted, ConditionFields fields) {
        List<ConditionChange> changes = new ArrayList<>();
        boolean scopeChanged = false;
        for (ConditionField field : fields.list()) {
            if (field.kind() == ConditionField.Kind.ID) {
                continue;
            }
            String value = extracted.values().get(field.name());
            String old = values.get(field.name());
            if (value == null || value.equals(old)) {
                continue;
            }
            ConditionChange change = ConditionChange.set(field.name(), field.kind(), value, old);
            scopeChanged |= change.changesScope();
            changes.add(change);
        }
        if (scopeChanged) {
            ids.forEach((kind, set) -> {
                List<String> given = extracted.ids().getOrDefault(kind, List.of());
                set.stream().filter(id -> !given.contains(id)).forEach(id -> changes.add(ConditionChange.clear(kind, id)));
            });
        }
        for (ConditionField field : fields.list()) {
            if (field.kind() != ConditionField.Kind.ID) {
                continue;
            }
            Set<String> held = ids.getOrDefault(field.name(), Set.of());
            for (String id : extracted.ids().getOrDefault(field.name(), List.of())) {
                if (!held.contains(id)) {
                    changes.add(ConditionChange.set(field.name(), ConditionField.Kind.ID, id, null));
                }
            }
        }
        return new Merge(apply(changes), List.copyOf(changes));
    }

    /** Scope fields and plain values, in the order first set. */
    public Map<String, String> values() {
        return values;
    }

    /** The ids of each kind, in the order first set. */
    public Map<String, Set<String>> ids() {
        return ids;
    }

    public boolean isEmpty() {
        return values.isEmpty() && ids.isEmpty();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof CaseConditions that && values.equals(that.values) && ids.equals(that.ids);
    }

    @Override
    public int hashCode() {
        return Objects.hash(values, ids);
    }

    @Override
    public String toString() {
        return "CaseConditions" + values + ids;
    }

    /** The conditions after a message, and what it changed. */
    public record Merge(CaseConditions conditions, List<ConditionChange> changes) {

        public boolean scopeChanged() {
            return changes.stream().anyMatch(ConditionChange::changesScope);
        }

        /** The ids this message cleared. */
        public List<ConditionChange> cleared() {
            return changes.stream().filter(change -> change.action() == ConditionChange.Action.CLEAR).toList();
        }
    }

}
