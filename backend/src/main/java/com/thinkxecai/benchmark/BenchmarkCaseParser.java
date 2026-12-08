package com.thinkxecai.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.thinkxecai.model.CaseSplit;
import com.thinkxecai.model.QuestionType;

import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Turns one record of a release's case file into a {@link BenchmarkCase}. A record that lacks a required field or
 * holds a value the evaluation cannot store is refused with {@link IllegalArgumentException}, whose message names
 * the field; {@link ReleaseReader} adds the line.
 */
public final class BenchmarkCaseParser {

    private static final Set<String> QUESTION_TYPES = names(QuestionType.values());
    private static final Set<String> SPLITS = names(CaseSplit.values());

    /** The conversation mode of a question asked once, with every fact given: such a case has no script. */
    private static final String SINGLE_TURN = "single_turn_complete";

    private static final String DOCUMENT_EVIDENCE = "doc:";
    private static final ObjectMapper JSON = new ObjectMapper();

    private BenchmarkCaseParser() {
    }

    public static BenchmarkCase parse(JsonNode record) {
        JsonNode groundTruth = record.path("ground_truth");
        List<String> documents = new ArrayList<>();
        List<String> records = new ArrayList<>();
        for (String id : texts(record, "resolved_evidence_ids")) {
            (id.startsWith(DOCUMENT_EVIDENCE) ? documents : records).add(id);
        }
        JsonNode conversation = record.get("conversation");
        boolean singleTurn = conversation == null || conversation.isNull()
                || SINGLE_TURN.equals(conversation.path("mode").asText());
        return new BenchmarkCase(
                requiredText(record, "question_id"),
                requiredText(record, "question"),
                oneOf(record, "question_type", QUESTION_TYPES),
                difficulty(record),
                oneOf(record, "split", SPLITS),
                instant(record),
                optionalText(record, "api_version_context"),
                optionalText(groundTruth, "canonical_answer"),
                json(assertions(groundTruth.path("required_assertions"))),
                json(array(groundTruth, "negative_assertions")),
                json(array(record, "required_tools")),
                json(array(record, "expected_hops")),
                json(array(record, "forbidden_shortcuts")),
                singleTurn ? null : json(conversation),
                List.copyOf(documents),
                List.copyOf(records),
                json(record));
    }

    /** The benchmark's {@code {assertion_id, text}} as {@code {assertionId, text}}. */
    private static ArrayNode assertions(JsonNode source) {
        ArrayNode out = JSON.createArrayNode();
        if (source.isMissingNode() || source.isNull()) {
            return out;
        }
        if (!source.isArray()) {
            throw new IllegalArgumentException("ground_truth.required_assertions is not a list");
        }
        for (JsonNode assertion : source) {
            String text = assertion.path("text").asText(null);
            if (text == null || !assertion.path("text").isTextual()) {
                throw new IllegalArgumentException("a required assertion has no text");
            }
            out.addObject().put("assertionId", assertion.path("assertion_id").asText(null)).put("text", text);
        }
        return out;
    }

    private static int difficulty(JsonNode record) {
        JsonNode value = record.get("difficulty");
        if (value == null || !value.isInt() || value.asInt() < 1 || value.asInt() > 5) {
            throw new IllegalArgumentException("difficulty must be a whole number from 1 to 5");
        }
        return value.asInt();
    }

    private static OffsetDateTime instant(JsonNode record) {
        String value = optionalText(record, "as_of");
        if (value == null) {
            return null;
        }
        try {
            return OffsetDateTime.parse(value);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("as_of is not a date and time with an offset");
        }
    }

    private static String oneOf(JsonNode record, String field, Set<String> allowed) {
        String value = requiredText(record, field).toUpperCase(Locale.ROOT);
        if (!allowed.contains(value)) {
            throw new IllegalArgumentException(field + " is not one of " + allowed.stream().sorted().toList());
        }
        return value;
    }

    private static String requiredText(JsonNode node, String field) {
        String value = optionalText(node, field);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is missing");
        }
        return value;
    }

    private static String optionalText(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isTextual()) {
            throw new IllegalArgumentException(field + " is not text");
        }
        return value.asText();
    }

    private static List<String> texts(JsonNode node, String field) {
        List<String> out = new ArrayList<>();
        for (JsonNode item : array(node, field)) {
            if (!item.isTextual()) {
                throw new IllegalArgumentException(field + " holds a value that is not text");
            }
            out.add(item.asText());
        }
        return out;
    }

    /** The field's list; a missing or null field is an empty list. */
    private static JsonNode array(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return JSON.createArrayNode();
        }
        if (!value.isArray()) {
            throw new IllegalArgumentException(field + " is not a list");
        }
        return value;
    }

    private static String json(JsonNode node) {
        try {
            return JSON.writeValueAsString(node);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Set<String> names(Enum<?>[] values) {
        return Arrays.stream(values).map(Enum::name).collect(Collectors.toUnmodifiableSet());
    }
}
