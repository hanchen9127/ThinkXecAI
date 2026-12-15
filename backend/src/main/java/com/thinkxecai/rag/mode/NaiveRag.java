package com.thinkxecai.rag.mode;

import com.thinkxecai.rag.retrieval.NaiveRetrieval;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Naive: one fixed {@link NaiveRetrieval} with the question before the first Think (ADR 070). */
@Component
public class NaiveRag extends FixedRetrievalMode {

    public static final String NAME = "NAIVE";

    public NaiveRag(@Value("${thinkxecai.rag.naive.k}") int k) {
        super(NaiveRetrieval.NAME, "thinkxecai.rag.naive.k", k);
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

}
