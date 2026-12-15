package com.thinkxecai.rag.mode;

import org.springframework.ai.tool.ToolCallback;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * What the modes with one fixed retrieval share (ADR 070): the question is searched once, before the first Think,
 * and the model gets no retrieval tool. An agent without knowledge bases retrieves nothing and gets no guidance.
 */
abstract class FixedRetrievalMode implements RagMode {

    /** After the knowledge-base list (ADR 069): the model may still use its own knowledge and other tools. */
    static final String GUIDANCE = "Sections retrieved from these knowledge bases for the current question are "
            + "attached to it under \"" + RetrievedContext.HEADING + "\". Use them where they apply, and say so "
            + "when they do not contain the answer.";

    /**
     * The most sections a run may attach. Each one goes into every model call of the run, so a mistyped k (300
     * for 3) would only show as failing model calls; refused at startup instead, with room for measuring.
     */
    static final int MAX_K = 20;

    private final String strategy;
    private final int k;

    /** @param kSetting the setting {@code k} comes from, named when it is out of range */
    FixedRetrievalMode(String strategy, String kSetting, int k) {
        if (k < 1 || k > MAX_K) {
            throw new IllegalStateException(kSetting + " must be between 1 and " + MAX_K + ", got " + k);
        }
        this.strategy = strategy;
        this.k = k;
    }

    @Override
    public final Set<String> strategies() {
        return Set.of(strategy);
    }

    @Override
    public final Optional<RetrievalPlan> plan(RagContext context) {
        return context.hasKnowledgeBases() ? Optional.of(new RetrievalPlan(strategy, k)) : Optional.empty();
    }

    @Override
    public final List<ToolCallback> retrievalTools(RagContext context) {
        return List.of();
    }

    @Override
    public final String guidance(RagContext context) {
        return context.hasKnowledgeBases() ? GUIDANCE : "";
    }

}
