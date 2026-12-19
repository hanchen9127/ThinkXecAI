package com.thinkxecai.datatool;

import java.util.List;
import java.util.Objects;

/**
 * One argument of a {@link DataTool}: its JSON Schema and the check of the model's value come from here, so the
 * two cannot disagree (ADR 094).
 *
 * @param values the allowed values of an {@link Type#ENUM}; empty for every other type
 */
public record DataToolParameter(String name, Type type, boolean required, List<String> values, String description) {

    /** How a value is given and checked. */
    public enum Type {
        /** A record id as the user would type it: a non-blank string of at most 200 characters. */
        ID,
        /** A non-blank string of at most 200 characters, used only as a bound value. */
        TEXT,
        /** One of {@link #values()}. */
        ENUM,
        /** An ISO 8601 time with an offset, for example {@code 2026-03-01T12:00:00Z}. */
        TIME,
        /** An ISO 8601 date, for example {@code 2026-03-01}. */
        DATE,
        /** A non-blank string of at most {@link #MAX_QUERY} characters: search text, used only as a bound value. */
        QUERY,
        /** At most {@link #MAX_ITEMS} non-blank strings of at most {@link #MAX_TEXT} characters each. */
        TEXTS,
        BOOLEAN,
        INTEGER
    }

    /** The longest {@link Type#ID} or {@link Type#TEXT} value. */
    public static final int MAX_TEXT = 200;

    /** The longest {@link Type#QUERY} value. */
    public static final int MAX_QUERY = 1000;

    /** The most items of a {@link Type#TEXTS} value. */
    public static final int MAX_ITEMS = 20;

    public DataToolParameter {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(description, "description");
        values = List.copyOf(values);
        if ((type == Type.ENUM) == values.isEmpty()) {
            throw new IllegalArgumentException(name + ": an ENUM needs values, and only an ENUM has them");
        }
    }

    public static DataToolParameter required(String name, Type type, String description) {
        return new DataToolParameter(name, type, true, List.of(), description);
    }

    public static DataToolParameter optional(String name, Type type, String description) {
        return new DataToolParameter(name, type, false, List.of(), description);
    }

    public static DataToolParameter requiredEnum(String name, List<String> values, String description) {
        return new DataToolParameter(name, Type.ENUM, true, values, description);
    }

    public static DataToolParameter optionalEnum(String name, List<String> values, String description) {
        return new DataToolParameter(name, Type.ENUM, false, values, description);
    }

}
