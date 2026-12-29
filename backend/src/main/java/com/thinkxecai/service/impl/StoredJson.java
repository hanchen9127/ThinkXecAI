package com.thinkxecai.service.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.thinkxecai.common.JsonText;

/** Reads the evaluation tables' JSONB columns, given as JSON text, with the plain mapper they were written with. */
final class StoredJson {

    private StoredJson() {
    }

    /** Null for a null column. */
    static <T> T read(String json, TypeReference<T> type) {
        return JsonText.readOrNull(JsonText.PLAIN, json, type, "A stored evaluation value could not be read");
    }

}
