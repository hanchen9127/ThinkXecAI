package com.thinkxecai.common;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.Nullable;

/**
 * Stored JSON values as text: the JSONB columns' contents and what is logged (ADR 107). The caller passes the mapper,
 * because Spring's and a plain one do not write the same text (dates, for one), so a stored value keeps the form it
 * has always had. A failure is an {@link IllegalStateException}: with the caller's message, or with none, which then
 * reads as the cause.
 */
public final class JsonText {

    /**
     * A mapper with Jackson's defaults, for the values written with one before ADR 107. Private and never configured,
     * so no caller can change the text of every column written with it.
     */
    private static final ObjectMapper PLAIN = new ObjectMapper();

    private JsonText() {
    }

    /** {@code value} as JSON text; a null value is the text {@code null}. */
    public static String write(ObjectMapper mapper, @Nullable Object value, @Nullable String failure) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw failed(failure, e);
        }
    }

    /** {@code value} as JSON text; null stays null, so a column is left empty rather than holding JSON null. */
    @Nullable
    public static String writeOrNull(ObjectMapper mapper, @Nullable Object value, @Nullable String failure) {
        return value == null ? null : write(mapper, value, failure);
    }

    public static <T> T read(ObjectMapper mapper, String json, TypeReference<T> type, @Nullable String failure) {
        try {
            return mapper.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw failed(failure, e);
        }
    }

    public static <T> T read(ObjectMapper mapper, String json, Class<T> type, @Nullable String failure) {
        try {
            return mapper.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw failed(failure, e);
        }
    }

    /** Null for a null column. */
    @Nullable
    public static <T> T readOrNull(ObjectMapper mapper, @Nullable String json, TypeReference<T> type,
                                   @Nullable String failure) {
        return json == null ? null : read(mapper, json, type, failure);
    }

    /** As {@link #write}, with the plain mapper. */
    public static String writePlain(@Nullable Object value, @Nullable String failure) {
        return write(PLAIN, value, failure);
    }

    /** As {@link #read(ObjectMapper, String, Class, String)}, with the plain mapper. */
    public static <T> T readPlain(String json, Class<T> type, @Nullable String failure) {
        return read(PLAIN, json, type, failure);
    }

    /** As {@link #readOrNull}, with the plain mapper. */
    @Nullable
    public static <T> T readPlainOrNull(@Nullable String json, TypeReference<T> type, @Nullable String failure) {
        return readOrNull(PLAIN, json, type, failure);
    }

    /** {@code json} as a tree, with the plain mapper. */
    public static JsonNode readPlainTree(String json) throws JsonProcessingException {
        return PLAIN.readTree(json);
    }

    private static IllegalStateException failed(@Nullable String failure, JsonProcessingException cause) {
        return failure == null ? new IllegalStateException(cause) : new IllegalStateException(failure, cause);
    }

}
