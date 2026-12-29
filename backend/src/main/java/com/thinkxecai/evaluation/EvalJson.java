package com.thinkxecai.evaluation;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.thinkxecai.common.JsonText;

/** The JSON text of the evaluation tables' JSONB columns, with the plain mapper they have always been written with. */
final class EvalJson {

    private EvalJson() {
    }

    static String write(Object value) {
        return JsonText.write(JsonText.PLAIN, value, null);
    }

    static JsonNode read(String json) throws JsonProcessingException {
        return JsonText.PLAIN.readTree(json);
    }

}
