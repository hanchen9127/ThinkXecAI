package com.thinkxecai.rag.mode;

import com.thinkxecai.rag.retrieval.HybridRetrieval;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Hybrid: one fixed {@link HybridRetrieval} with the question before the first Think (ADR 087). */
@Component
public class HybridRag extends FixedRetrievalMode {

    public static final String NAME = "HYBRID";

    public HybridRag(@Value("${thinkxecai.rag.hybrid.k}") int k) {
        super(HybridRetrieval.NAME, "thinkxecai.rag.hybrid.k", k);
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String label() {
        return "Hybrid";
    }

    @Override
    public String description() {
        return "Searches by meaning and by keywords with each question, re-ranks what it finds, then answers.";
    }

    @Override
    public int order() {
        return 20;
    }

}
