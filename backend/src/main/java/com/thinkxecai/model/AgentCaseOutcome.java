package com.thinkxecai.model;

/**
 * How the agent's run of one evaluation case ended (V19, ADR 097): with an answer, by {@code terminate}, with a
 * question to the user, at the step cap, at the model-call limit, or with an error, its own or a tool's.
 */
public enum AgentCaseOutcome { ANSWERED, TERMINATED, ASKED_USER, MAX_STEPS, MODEL_CALLS, FAILED }
