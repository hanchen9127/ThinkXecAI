package com.thinkxecai.model.vo;

import java.util.List;

/**
 * The agent of an Agentic evaluation run as it was when the run was accepted (ADR 097); a later change of the agent,
 * or its deletion, does not change it. Also the shape stored in {@code eval_run.agent}.
 */
public record EvalRunAgentVO(String id, String name, String model, List<String> toolPacks, int maxModelCalls,
                             int maxToolCalls) {
}
