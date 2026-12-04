package com.thinkxecai.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A document's front matter (ADR 075): every key as YAML read it, in the file's order, the known keys already
 * checked for their types. Values may be null (effective_to: null), so the map is not a {@code Map.copyOf}.
 */
public record FrontMatter(Map<String, Object> values) {

    public FrontMatter {
        values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }

    /** The document id, null when the front matter has none. */
    public String docId() {
        return (String) values.get("doc_id");
    }

}
