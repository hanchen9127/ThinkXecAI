package com.thinkxecai.rag.mode;

import org.springframework.ai.tool.ToolCallback;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * A {@link RagMode} for tests, shared so a new {@code RagMode} method is added to the tests in one place. The record's
 * components are the mode's own answers: {@code name()}, {@code label()}, {@code description()}, {@code order()}, and
 * {@code strategies()} come straight from them; it plans {@code plan} and gives {@code guidance} whatever the
 * context, and offers no retrieval tool.
 */
public record StubRagMode(String name, String label, String description, int order, Set<String> strategies,
                          Optional<RetrievalPlan> plan, String guidance) implements RagMode {

    /** A described mode that plans {@code strategy} with k 3 and gives no guidance. */
    public static StubRagMode of(String name, String label, String description, int order, String strategy) {
        return new StubRagMode(name, label, description, order, Set.of(strategy),
                Optional.of(new RetrievalPlan(strategy, 3)), "");
    }

    /** A mode whose texts only need to be present: the label and description are derived from the name. */
    public static StubRagMode of(String name, String strategy) {
        return of(name, name + " label", name + " description", 10, strategy);
    }

    @Override
    public Optional<RetrievalPlan> plan(RagContext context) {
        return plan;
    }

    @Override
    public List<ToolCallback> retrievalTools(RagContext context) {
        return List.of();
    }

    @Override
    public String guidance(RagContext context) {
        return guidance;
    }

}
