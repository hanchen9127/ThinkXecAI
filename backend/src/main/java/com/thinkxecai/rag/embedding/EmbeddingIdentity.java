package com.thinkxecai.rag.embedding;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * What made a set of vectors: two vectors are comparable only when every part is equal (ADR 078). A knowledge
 * base records the identity its chunks were embedded with; each embedding has the current one.
 *
 * @param provider   the embedding service, {@code ollama}
 * @param model      the configured model name, as in the configuration
 * @param digest     the model's digest as the service lists it, so a model pulled again with new weights differs
 * @param dimensions the numbers in each vector
 * @param input      what is embedded for a chunk, {@code title}
 */
public record EmbeddingIdentity(String provider, String model, String digest, int dimensions, String input) {

    /** The size {@code chunk_bge_m3.embedding VECTOR(1024)} holds. */
    public static final int DIMENSIONS = 1024;
    /** A chunk is embedded from its section title alone, as in version 1. */
    public static final String TITLE = "title";

    /**
     * Each part in which {@code recorded} differs from this (current) identity, with both values, for the log;
     * empty when they match. A knowledge base without a recorded identity is one difference.
     */
    public List<String> differences(EmbeddingIdentity recorded) {
        if (recorded == null) {
            return List.of("no embedding identity recorded");
        }
        List<String> differences = new ArrayList<>();
        compare(differences, "provider", recorded.provider, provider);
        compare(differences, "model", recorded.model, model);
        compare(differences, "digest", recorded.digest, digest);
        compare(differences, "dimensions", recorded.dimensions, dimensions);
        compare(differences, "input", recorded.input, input);
        return differences;
    }

    private static void compare(List<String> differences, String part, Object recorded, Object current) {
        if (!Objects.equals(recorded, current)) {
            differences.add(part + " recorded " + recorded + ", current " + current);
        }
    }

}
