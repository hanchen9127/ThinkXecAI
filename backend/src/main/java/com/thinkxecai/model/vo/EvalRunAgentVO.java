package com.thinkxecai.model.vo;

import java.util.List;
import org.springframework.lang.Nullable;

/**
 * The agent of an agent evaluation run as it was when the run was accepted (ADR 097, ADR 100); a later change of the
 * agent, or its deletion, does not change it. Also the shape stored in {@code eval_run.agent}.
 *
 * @param ragMode       the agent's mode; a run stored before modes other than Agentic could be run has none, and reads
 *                      as {@code AGENTIC}
 * @param toolPacks     the data tool packs offered to it; empty for a mode that offers none
 * @param maxModelCalls the mode's limit on model calls in one run; null for a fixed pipeline, which has none
 * @param maxToolCalls  the mode's limit on tool calls in one run; null for a fixed pipeline
 */
public record EvalRunAgentVO(String id, String name, String ragMode, String model, List<String> toolPacks,
                             @Nullable Integer maxModelCalls, @Nullable Integer maxToolCalls) {

    /** The mode of every agent run stored before ADR 100. */
    private static final String STORED_MODE = "AGENTIC";

    public EvalRunAgentVO {
        ragMode = ragMode == null ? STORED_MODE : ragMode;
    }

}
