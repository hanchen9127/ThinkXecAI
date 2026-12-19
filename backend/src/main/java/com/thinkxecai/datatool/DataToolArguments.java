package com.thinkxecai.datatool;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.thinkxecai.agent.tool.ToolCallFailure;
import com.thinkxecai.model.ToolFailureKind;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * A data tool call's arguments, checked against its parameters (ADR 094): an object with only the parameters'
 * names, every required one present, each value of its type, enum values among the allowed ones, and times in ISO
 * 8601 with an offset. A JSON null counts as not given. Any other call fails as {@code INVALID_ARGUMENTS}, naming
 * the argument, before a query runs. Also writes the JSON Schema the model sees, from the same parameters.
 */
public final class DataToolArguments {

    private final Map<String, Object> values;

    private DataToolArguments(Map<String, Object> values) {
        this.values = Collections.unmodifiableMap(values);
    }

    /** For tests and for tools that build arguments themselves; the values are not checked. */
    public static DataToolArguments of(Map<String, Object> values) {
        return new DataToolArguments(new LinkedHashMap<>(values));
    }

    public static DataToolArguments parse(String input, List<DataToolParameter> parameters, ObjectMapper objectMapper) {
        JsonNode root;
        try {
            root = input == null || input.isBlank() ? objectMapper.createObjectNode() : objectMapper.readTree(input);
        } catch (JsonProcessingException e) {
            throw invalid("The arguments are not JSON.");
        }
        if (!(root instanceof ObjectNode object)) {
            throw invalid("The arguments must be a JSON object.");
        }
        Map<String, DataToolParameter> byName = parameters.stream()
                .collect(Collectors.toMap(DataToolParameter::name, parameter -> parameter, (a, b) -> a,
                        LinkedHashMap::new));
        Iterator<String> names = object.fieldNames();
        while (names.hasNext()) {
            String name = names.next();
            if (!byName.containsKey(name)) {
                throw invalid("Unknown argument: " + name + ". Allowed: " + String.join(", ", byName.keySet()) + ".");
            }
        }
        Map<String, Object> values = new LinkedHashMap<>();
        for (DataToolParameter parameter : parameters) {
            JsonNode node = object.get(parameter.name());
            if (node == null || node.isNull()) {
                if (parameter.required()) {
                    throw invalid(parameter.name() + " is required.");
                }
                continue;
            }
            values.put(parameter.name(), value(parameter, node));
        }
        return new DataToolArguments(values);
    }

    private static Object value(DataToolParameter parameter, JsonNode node) {
        String name = parameter.name();
        switch (parameter.type()) {
            case BOOLEAN -> {
                if (!node.isBoolean()) {
                    throw invalid(name + " must be true or false.");
                }
                return node.booleanValue();
            }
            case INTEGER -> {
                if (!node.isIntegralNumber() || !node.canConvertToInt()) {
                    throw invalid(name + " must be a whole number.");
                }
                return node.intValue();
            }
            case TEXTS -> {
                return texts(name, node);
            }
            default -> {
                if (!node.isTextual()) {
                    throw invalid(name + " must be a string.");
                }
                // Trimmed, as a run's repeat check compares them (ADR 095): " sandbox" and "sandbox" are one value.
                String text = node.textValue().strip();
                if (text.isBlank()) {
                    throw invalid(name + " must not be blank.");
                }
                return switch (parameter.type()) {
                    case ENUM -> {
                        if (!parameter.values().contains(text)) {
                            throw invalid(name + " must be one of: " + String.join(", ", parameter.values()) + ".");
                        }
                        yield text;
                    }
                    case TIME -> time(name, text);
                    case DATE -> date(name, text);
                    case QUERY -> {
                        if (text.length() > DataToolParameter.MAX_QUERY) {
                            throw invalid(name + " must be at most " + DataToolParameter.MAX_QUERY + " characters.");
                        }
                        yield text;
                    }
                    default -> {
                        if (text.length() > DataToolParameter.MAX_TEXT) {
                            throw invalid(name + " must be at most " + DataToolParameter.MAX_TEXT + " characters.");
                        }
                        yield text;
                    }
                };
            }
        }
    }

    private static List<String> texts(String name, JsonNode node) {
        if (!node.isArray()) {
            throw invalid(name + " must be a list of strings.");
        }
        if (node.size() > DataToolParameter.MAX_ITEMS) {
            throw invalid(name + " must have at most " + DataToolParameter.MAX_ITEMS + " items.");
        }
        List<String> texts = new ArrayList<>(node.size());
        for (JsonNode item : node) {
            if (!item.isTextual()) {
                throw invalid(name + " must hold only non-blank strings.");
            }
            // Trimmed before the checks, like a single text value.
            String text = item.textValue().strip();
            if (text.isBlank()) {
                throw invalid(name + " must hold only non-blank strings.");
            }
            if (text.length() > DataToolParameter.MAX_TEXT) {
                throw invalid(name + " items must be at most " + DataToolParameter.MAX_TEXT + " characters.");
            }
            texts.add(text);
        }
        return List.copyOf(texts);
    }

    private static LocalDate date(String name, String text) {
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException e) {
            throw invalid(name + " must be an ISO 8601 date, for example 2026-03-01.");
        }
    }

    private static OffsetDateTime time(String name, String text) {
        try {
            return OffsetDateTime.parse(text).withOffsetSameInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException e) {
            throw invalid(name + " must be an ISO 8601 time with an offset, for example 2026-03-01T12:00:00Z.");
        }
    }

    /** The JSON Schema of {@code parameters}: typed, required ones listed, enums, nothing else allowed. */
    public static ObjectNode schema(List<DataToolParameter> parameters, ObjectMapper objectMapper) {
        ObjectNode schema = objectMapper.createObjectNode();
        schema.put("type", "object");
        ObjectNode properties = schema.putObject("properties");
        ArrayNode required = objectMapper.createArrayNode();
        for (DataToolParameter parameter : parameters) {
            ObjectNode property = properties.putObject(parameter.name());
            switch (parameter.type()) {
                case BOOLEAN -> property.put("type", "boolean");
                case INTEGER -> property.put("type", "integer");
                case ENUM -> {
                    property.put("type", "string");
                    ArrayNode values = property.putArray("enum");
                    parameter.values().forEach(values::add);
                }
                case TIME -> {
                    property.put("type", "string");
                    property.put("format", "date-time");
                }
                case DATE -> {
                    property.put("type", "string");
                    property.put("format", "date");
                }
                case QUERY -> {
                    property.put("type", "string");
                    property.put("minLength", 1);
                    property.put("maxLength", DataToolParameter.MAX_QUERY);
                }
                case TEXTS -> {
                    property.put("type", "array");
                    property.put("maxItems", DataToolParameter.MAX_ITEMS);
                    ObjectNode items = property.putObject("items");
                    items.put("type", "string");
                    items.put("minLength", 1);
                    items.put("maxLength", DataToolParameter.MAX_TEXT);
                }
                default -> {
                    property.put("type", "string");
                    property.put("minLength", 1);
                    property.put("maxLength", DataToolParameter.MAX_TEXT);
                }
            }
            property.put("description", parameter.description());
            if (parameter.required()) {
                required.add(parameter.name());
            }
        }
        schema.set("required", required);
        schema.put("additionalProperties", false);
        return schema;
    }

    private static ToolCallFailure invalid(String message) {
        return new ToolCallFailure(ToolFailureKind.INVALID_ARGUMENTS, message);
    }

    /** Whether the argument was given. */
    public boolean has(String name) {
        return values.containsKey(name);
    }

    /** A given string argument (ID, TEXT, QUERY or ENUM), or null. */
    public String text(String name) {
        return (String) values.get(name);
    }

    /** A given time argument in UTC, or null. */
    public OffsetDateTime time(String name) {
        return (OffsetDateTime) values.get(name);
    }

    /** A given date argument, or null. */
    public LocalDate date(String name) {
        return (LocalDate) values.get(name);
    }

    /** A given list of strings, or null. */
    @SuppressWarnings("unchecked")
    public List<String> texts(String name) {
        return (List<String>) values.get(name);
    }

    /** A given boolean argument, or null. */
    public Boolean flag(String name) {
        return (Boolean) values.get(name);
    }

    /** A given integer argument, or null. */
    public Integer number(String name) {
        return (Integer) values.get(name);
    }

    /** Every given argument by name, in the parameters' order. */
    public Map<String, Object> values() {
        return values;
    }

}
