package com.thinkxecai.datatool;

import java.util.List;

/**
 * A case condition a pack declares (ADR 096 §1): a value the user gives that its tools take, kept per chat session.
 * A scope field (such as an account) bounds what the ids mean, so changing it clears the ids the same message did not
 * repeat; an id kind collects the ids of one kind of record; a plain value has one value and clears nothing, as
 * {@code asOf} and {@code apiVersion}. The name is the tools' argument name.
 *
 * @param allowedValues the only values the field takes; empty for any
 */
public record ConditionField(String name, Kind kind, String description, List<String> allowedValues) {

    /** The time the question is about; every Agentic agent has it, so no pack declares it. */
    public static final String AS_OF = DataToolCallback.AS_OF;
    /** The API version the question is about; every Agentic agent has it, so no pack declares it. */
    public static final String API_VERSION = "apiVersion";

    public enum Kind { SCOPE, ID, VALUE }

    public ConditionField {
        allowedValues = allowedValues == null ? List.of() : List.copyOf(allowedValues);
    }

    public static ConditionField scope(String name, String description) {
        return new ConditionField(name, Kind.SCOPE, description, List.of());
    }

    public static ConditionField scope(String name, String description, List<String> allowedValues) {
        return new ConditionField(name, Kind.SCOPE, description, allowedValues);
    }

    public static ConditionField id(String name, String description) {
        return new ConditionField(name, Kind.ID, description, List.of());
    }

    public static ConditionField value(String name, String description) {
        return new ConditionField(name, Kind.VALUE, description, List.of());
    }

}
