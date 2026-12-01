package com.thinkxecai.rag.mode;

import com.thinkxecai.rag.retrieval.RetrievedChunk;

import java.util.ArrayList;
import java.util.List;

/**
 * The block a fixed retrieval attaches to the question in the run's memory (ADR 069): numbered by rank,
 * each section's title, a line naming its document and knowledge base, then its content. Built per run,
 * never stored.
 */
public final class RetrievedContext {

    public static final String HEADING = "Retrieved context:";
    public static final String NO_MATCH = "No matching sections were found in your knowledge bases.";

    private RetrievedContext() {
    }

    public static String attach(String question, List<RetrievedChunk> chunks) {
        StringBuilder text = new StringBuilder(question).append("\n\n").append(HEADING).append("\n\n");
        if (chunks.isEmpty()) {
            return text.append(NO_MATCH).toString();
        }
        List<String> entries = new ArrayList<>(chunks.size());
        for (RetrievedChunk chunk : chunks) {
            String entry = "[" + chunk.rank() + "] " + chunk.title() + "\n"
                    + "(from: " + chunk.documentName() + ", knowledge base: " + chunk.kbName() + ")";
            entries.add(chunk.content().isBlank() ? entry : entry + "\n" + chunk.content());
        }
        return text.append(String.join("\n\n", entries)).toString();
    }

}
