package com.thinkxecai.conditions;

import com.thinkxecai.datatool.ConditionField;

/**
 * One value set or cleared by a message (ADR 096 §4), as stored in {@code session_condition}.
 *
 * @param kind     the field's kind, kept so the conditions can be rebuilt without the agent's packs
 * @param replaces for a correction of a scope field or plain value, the value it replaced; else null
 */
public record ConditionChange(String field, ConditionField.Kind kind, String value, Action action, String replaces) {

    public enum Action { SET, CLEAR }

    public static ConditionChange set(String field, ConditionField.Kind kind, String value, String replaces) {
        return new ConditionChange(field, kind, value, Action.SET, replaces);
    }

    public static ConditionChange clear(String field, String value) {
        return new ConditionChange(field, ConditionField.Kind.ID, value, Action.CLEAR, null);
    }

    /** A scope field that had another value: the change that clears the ids not repeated. */
    public boolean changesScope() {
        return action == Action.SET && kind == ConditionField.Kind.SCOPE && replaces != null;
    }

}
