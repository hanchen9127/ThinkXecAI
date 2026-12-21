package com.thinkxecai.evaluation;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** The JSON text of the evaluation tables' JSONB columns. */
final class EvalJson {

    private static final ObjectMapper JSON = new ObjectMapper();

    private EvalJson() {
    }

    static String write(Object value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    static JsonNode read(String json) throws JsonProcessingException {
        return JSON.readTree(json);
    }

}
