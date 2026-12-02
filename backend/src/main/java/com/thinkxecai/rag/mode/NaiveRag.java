package com.thinkxecai.rag.mode;

import com.thinkxecai.rag.retrieval.NaiveRetrieval;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Naive: one fixed retrieval with the question before the first Think, through {@link NaiveRetrieval}, and
 * no retrieval tool (ADR 070). An agent without knowledge bases retrieves nothing and gets no guidance.
 */
@Component
public class NaiveRag implements RagMode {

    public static final String NAME = "NAIVE";

    /** After the knowledge-base list (ADR 069): the model may still use its own knowledge and other tools. */
    static final String GUIDANCE = "Sections retrieved from these knowledge bases for the current question are "
            + "attached to it under \"" + RetrievedContext.HEADING + "\". Use them where they apply, and say so "
            + "when they do not contain the answer.";

    /**
     * The most sections a run may attach. Each one goes into every model call of the run, so a mistyped k (300
     * for 3) would only show as failing model calls; refused at startup instead, with room for measuring.
     */
    static final int MAX_K = 20;

    private final int k;

    public NaiveRag(@Value("${thinkxecai.rag.naive.k}") int k) {
        if (k < 1 || k > MAX_K) {
            throw new IllegalStateException("thinkxecai.rag.naive.k must be between 1 and " + MAX_K + ", got " + k);
        }
        this.k = k;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String label() {
        return "Naive";
    }

    @Override
    public String description() {
        return "Searches your knowledge bases with each question, then answers.";
    }

    @Override
    public int order() {
        return 10;
    }

    @Override
    public Set<String> strategies() {
        return Set.of(NaiveRetrieval.NAME);
    }

    @Override
    public Optional<RetrievalPlan> plan(RagContext context) {
        return context.hasKnowledgeBases() ? Optional.of(new RetrievalPlan(NaiveRetrieval.NAME, k)) : Optional.empty();
    }

    @Override
    public List<ToolCallback> retrievalTools(RagContext context) {
        return List.of();
    }

    @Override
    public String guidance(RagContext context) {
        return context.hasKnowledgeBases() ? GUIDANCE : "";
    }

}
