package com.thinkxecai.evaluation.conversation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What the simulated user listens for (ADR 100 §4, §7): the keywords of each category of fact, and the reply it gives
 * when a question asks for no fact it still holds. They come from a private file, never from the repository, written
 * as {@code {"categories": {"<category>": ["<keyword>", ...]}, "fallback": "<reply>"}}.
 *
 * @param categories each category's keywords, in lower case
 * @param fallback   the reply to a question that asks for nothing left to give
 */
public record UserKeywords(Map<String, List<String>> categories, String fallback) {

    private static final ObjectMapper JSON = new ObjectMapper();

    public UserKeywords {
        Map<String, List<String>> lower = new LinkedHashMap<>();
        categories.forEach((category, keywords) -> lower.put(category,
                keywords.stream().map(keyword -> keyword.toLowerCase(Locale.ROOT)).toList()));
        categories = Map.copyOf(lower);
    }

    /**
     * The keywords in {@code file}.
     *
     * @throws IllegalArgumentException when it cannot be read, or is not an object of categories with at least one
     *                                  keyword each and a fallback reply that is not blank
     */
    public static UserKeywords read(Path file) {
        String text;
        try {
            text = Files.readString(file);
        } catch (IOException | RuntimeException e) {
            throw new IllegalArgumentException("the file cannot be read");
        }
        JsonNode root;
        try {
            root = JSON.readTree(text);
        } catch (IOException | RuntimeException e) {
            throw new IllegalArgumentException("the file is not JSON");
        }
        if (root == null || !root.path("categories").isObject() || root.path("categories").isEmpty()) {
            throw new IllegalArgumentException("it has no categories");
        }
        Map<String, List<String>> categories = new LinkedHashMap<>();
        Iterator<Map.Entry<String, JsonNode>> fields = root.path("categories").fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> field = fields.next();
            List<String> keywords = new ArrayList<>();
            for (JsonNode keyword : field.getValue()) {
                if (!keyword.isTextual() || keyword.asText().isBlank()) {
                    throw new IllegalArgumentException("a keyword of " + field.getKey() + " is not text");
                }
                keywords.add(keyword.asText());
            }
            if (!field.getValue().isArray() || keywords.isEmpty()) {
                throw new IllegalArgumentException(field.getKey() + " has no keywords");
            }
            categories.put(field.getKey(), keywords);
        }
        JsonNode fallback = root.path("fallback");
        if (!fallback.isTextual() || fallback.asText().isBlank()) {
            throw new IllegalArgumentException("it has no fallback reply");
        }
        return new UserKeywords(categories, fallback.asText());
    }

}
