package com.thinkxecai.rag.embedding;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/**
 * What is embedded for a chunk (ADR 081), set by {@code thinkxecai.embedding.input} and recorded in each knowledge
 * base's embedding identity under its configured name. A query is always embedded as its own text.
 */
public enum EmbeddingInput {

    /** The section title alone, as in version 1. */
    TITLE("title"),
    /** The title, a blank line, the section content. */
    TITLE_CONTENT("title-content"),
    /** The heading path joined by {@code " > "}, a blank line, the section content. */
    PATH_CONTENT("path-content");

    private static final String SEPARATOR = "\n\n";
    private static final String PATH_JOIN = " > ";

    private final String configName;

    EmbeddingInput(String configName) {
        this.configName = configName;
    }

    /** The name in the configuration and in a recorded identity. */
    public String configName() {
        return configName;
    }

    /**
     * The input with this configured name.
     *
     * @throws IllegalArgumentException for any other name, listing the known ones
     */
    public static EmbeddingInput fromConfigName(String name) {
        return Arrays.stream(values())
                .filter(input -> input.configName.equals(name))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("unknown embedding input " + name + "; use one of "
                        + Arrays.stream(values()).map(EmbeddingInput::configName).collect(Collectors.joining(", "))));
    }

    /**
     * The text embedded for a chunk.
     *
     * @param headingPath the titles from the outermost enclosing heading down to the chunk's own; a chunk stored
     *                    without one (null or empty) has a path of its title alone (ADR 081)
     */
    public String text(String title, List<String> headingPath, String content) {
        return switch (this) {
            case TITLE -> title;
            case TITLE_CONTENT -> title + SEPARATOR + content;
            case PATH_CONTENT -> path(title, headingPath) + SEPARATOR + content;
        };
    }

    /** The heading path joined by {@code " > "}, or the title for a chunk stored without one (null or empty). */
    public static String path(String title, List<String> headingPath) {
        return headingPath == null || headingPath.isEmpty() ? title : String.join(PATH_JOIN, headingPath);
    }

}
