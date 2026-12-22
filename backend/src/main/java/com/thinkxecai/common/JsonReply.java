package com.thinkxecai.common;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.Nullable;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A model reply that should be one JSON object: the case-condition extraction (ADR 096) and the judge (ADR 099). */
public final class JsonReply {

    private static final Pattern FENCED = Pattern.compile("^```(?:json)?\\s*(.*?)\\s*```$", Pattern.DOTALL);

    private JsonReply() {
    }

    /** The reply's one JSON object, also inside a Markdown code fence, which models add unasked; else empty. */
    public static Optional<JsonNode> object(ObjectMapper objectMapper, @Nullable String reply) {
        if (reply == null) {
            return Optional.empty();
        }
        String text = reply.strip();
        Matcher fenced = FENCED.matcher(text);
        if (fenced.matches()) {
            text = fenced.group(1);
        }
        try {
            JsonNode node = objectMapper.readTree(text);
            return node != null && node.isObject() ? Optional.of(node) : Optional.empty();
        } catch (JsonProcessingException e) {
            return Optional.empty();
        }
    }

}
