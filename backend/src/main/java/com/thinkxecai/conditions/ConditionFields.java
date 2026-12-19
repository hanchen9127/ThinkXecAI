package com.thinkxecai.conditions;

import com.fasterxml.jackson.databind.JsonNode;
import com.thinkxecai.datatool.ConditionField;
import com.thinkxecai.datatool.DataToolParameter;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * An Agentic agent's condition fields (ADR 096 §1): its packs' fields, then {@code asOf} and {@code apiVersion}, which
 * every Agentic agent has. Checks the values an extraction returned before they are merged (§2).
 */
public final class ConditionFields {

    /** A value's most characters, as the data tools' text arguments. */
    public static final int MAX_VALUE = DataToolParameter.MAX_TEXT;
    /** The most ids of one kind a message gives, as many as a tool's list argument takes; the rest are dropped. */
    public static final int MAX_IDS = DataToolParameter.MAX_ITEMS;

    static final ConditionField AS_OF = ConditionField.value(ConditionField.AS_OF,
            "The time the question is about, as an ISO-8601 date or date-time, for example 2026-03-02 or"
                    + " 2026-03-02T14:00:00Z.");
    static final ConditionField API_VERSION = ConditionField.value(ConditionField.API_VERSION,
            "The API version the question is about, for example 2025-01.");

    private final List<ConditionField> fields;
    private final Map<String, ConditionField> byName;

    private ConditionFields(List<ConditionField> fields) {
        this.fields = List.copyOf(fields);
        Map<String, ConditionField> named = new LinkedHashMap<>();
        fields.forEach(field -> named.putIfAbsent(field.name(), field));
        this.byName = named;
    }

    /** The packs' fields in their order, then {@code asOf} and {@code apiVersion}. */
    public static ConditionFields forAgent(List<ConditionField> packFields) {
        List<ConditionField> all = new ArrayList<>(packFields);
        all.add(AS_OF);
        all.add(API_VERSION);
        return new ConditionFields(all);
    }

    public List<ConditionField> list() {
        return fields;
    }

    /** The field named {@code name}; for the tests. */
    Optional<ConditionField> field(String name) {
        return Optional.ofNullable(byName.get(name));
    }

    /**
     * The values of {@code reply}, a JSON object by field name, that pass the checks: a field the agent has, a trimmed
     * non-blank string of at most {@link #MAX_VALUE} characters with no control character (a value is written into
     * the system message, so it cannot add a line), one of the allowed values where the field lists them, and for
     * {@code asOf} an ISO-8601 date or date-time. An id kind takes a list of such strings, or one, and keeps the first
     * {@link #MAX_IDS}. A null is not given; everything else is dropped by field name.
     */
    public Extracted check(JsonNode reply) {
        Map<String, String> values = new LinkedHashMap<>();
        Map<String, List<String>> ids = new LinkedHashMap<>();
        Set<String> dropped = new LinkedHashSet<>();
        reply.properties().forEach(entry -> {
            String name = entry.getKey();
            JsonNode node = entry.getValue();
            if (node.isNull()) {
                return;
            }
            ConditionField field = byName.get(name);
            if (field == null) {
                dropped.add(name);
                return;
            }
            if (field.kind() == ConditionField.Kind.ID) {
                List<JsonNode> items = new ArrayList<>();
                if (node.isArray()) {
                    node.forEach(items::add);
                } else {
                    items.add(node);
                }
                Set<String> kept = new LinkedHashSet<>();
                for (JsonNode item : items) {
                    Optional<String> text = text(field, item);
                    if (text.isPresent() && (kept.contains(text.get()) || kept.size() < MAX_IDS)) {
                        kept.add(text.get());
                    } else {
                        dropped.add(name);
                    }
                }
                if (!kept.isEmpty()) {
                    ids.put(name, List.copyOf(kept));
                }
            } else {
                text(field, node).ifPresentOrElse(text -> values.put(name, text), () -> dropped.add(name));
            }
        });
        return new Extracted(values, ids, List.copyOf(dropped));
    }

    private static Optional<String> text(ConditionField field, JsonNode node) {
        if (!node.isTextual()) {
            return Optional.empty();
        }
        String text = node.textValue().strip();
        if (text.isEmpty() || text.length() > MAX_VALUE || text.chars().anyMatch(Character::isISOControl)) {
            return Optional.empty();
        }
        if (!field.allowedValues().isEmpty() && !field.allowedValues().contains(text)) {
            return Optional.empty();
        }
        if (ConditionField.AS_OF.equals(field.name()) && !isIsoTime(text)) {
            return Optional.empty();
        }
        return Optional.of(text);
    }

    private static boolean isIsoTime(String text) {
        return parses(() -> LocalDate.parse(text)) || parses(() -> LocalDateTime.parse(text))
                || parses(() -> OffsetDateTime.parse(text));
    }

    private static boolean parses(Runnable parse) {
        try {
            parse.run();
            return true;
        } catch (DateTimeParseException e) {
            return false;
        }
    }

    /**
     * What an extraction gave that passed the checks.
     *
     * @param values  scope fields and plain values, by field
     * @param ids     each id kind's ids, in order, each once
     * @param dropped the names of fields with a value that did not pass, for the log
     */
    public record Extracted(Map<String, String> values, Map<String, List<String>> ids, List<String> dropped) {

        public Extracted {
            values = Map.copyOf(values);
            ids = Map.copyOf(ids);
            dropped = List.copyOf(dropped);
        }
    }

}
