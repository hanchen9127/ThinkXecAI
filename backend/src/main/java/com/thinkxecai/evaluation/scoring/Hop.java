package com.thinkxecai.evaluation.scoring;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;

/**
 * One expected step of a case, as its {@code expected_hops} list it: the search tools it uses, the operations it looks
 * up as {@code <group>.<operation>}, and what it concludes. A case's steps are its searches, its lookups and its
 * conclusion; a case without lookups has only searches.
 *
 * @param expected what the conclusion rests on; not empty only for the conclusion
 */
public record Hop(List<String> tools, List<String> operations, List<String> expected) {

    private static final ObjectMapper JSON = new ObjectMapper();

    public Hop {
        tools = List.copyOf(tools);
        operations = List.copyOf(operations);
        expected = List.copyOf(expected);
    }

    /** Whether the step is the conclusion, complete only when the answer supports every required statement. */
    boolean concludes() {
        return !expected.isEmpty();
    }

    /** The steps in a case's {@code expected_hops} JSON; a missing list is an empty one. */
    public static List<Hop> parse(String json) {
        JsonNode hops;
        try {
            hops = JSON.readTree(json);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("The expected steps are not JSON", e);
        }
        if (hops == null || !hops.isArray()) {
            throw new IllegalArgumentException("The expected steps are not a JSON list");
        }
        List<Hop> steps = new ArrayList<>();
        for (JsonNode hop : hops) {
            steps.add(new Hop(texts(hop, "tools"), texts(hop, "operations"), texts(hop, "expected")));
        }
        return steps;
    }

    private static List<String> texts(JsonNode hop, String field) {
        List<String> texts = new ArrayList<>();
        hop.path(field).forEach(value -> texts.add(value.asText()));
        return texts;
    }

}
