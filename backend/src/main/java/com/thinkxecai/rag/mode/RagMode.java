package com.thinkxecai.rag.mode;

import org.springframework.ai.tool.ToolCallback;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * How an agent gets knowledge in a run (ADR 070). Each implementation is a Spring bean, found by
 * {@link RagModeRegistry} under the name it gives; the registered names are the valid modes, so a new mode
 * is one new bean and needs no change to the runtime.
 */
public interface RagMode {

    /** Upper case, unique among modes, for example {@code "NAIVE"}. */
    String name();

    /** What people read for this mode, for example {@code "Naive"}; not blank (ADR 071). */
    String label();

    /** One English line on how this mode gets knowledge, shown with its label; not blank (ADR 071). */
    String description();

    /**
     * Where this mode is listed: lower first, from simple to advanced (Naive 10, Hybrid 20; Agentic is expected at
     * 30), so a new mode picks its place without editing the others (ADR 071). Ties are listed by name.
     */
    int order();

    /** The strategy names this mode may plan with; startup fails when one is not registered. */
    Set<String> strategies();

    /** A fixed retrieval before the first Think, or none. */
    Optional<RetrievalPlan> plan(RagContext context);

    /** Tools that let the model retrieve by itself; none for a fixed pipeline. */
    List<ToolCallback> retrievalTools(RagContext context);

    /** The mode's part of the runtime instructions, after the knowledge-base list; empty for none. */
    String guidance(RagContext context);

    /**
     * Whether a run of this mode offers the tools of the agent's data tool packs (ADR 083). The fixed pipelines do
     * not: their agents keep the list, and their runs offer none of its tools.
     */
    default boolean offersDataToolPacks() {
        return false;
    }

    /**
     * The model-call and tool-call limits of a run of this mode beyond the step cap (ADR 095); none for a fixed
     * pipeline, whose runs have only the step cap.
     */
    default Optional<RunLimits> limits() {
        return Optional.empty();
    }

    /**
     * Whether a run of this mode reads the case conditions of the message it answers and states them (ADR 096); the
     * fixed pipelines do not.
     */
    default boolean keepsConditions() {
        return false;
    }

}
