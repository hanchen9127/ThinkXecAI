package com.thinkxecai.model;

/** How a chat run ended (ADR 102); mirrors the CHECK constraint on {@code chat_run.outcome}. */
public enum ChatRunOutcome {
    ANSWERED, ASKED_USER, TERMINATED, STOPPED, MAX_STEPS, MODEL_CALLS, FAILED
}
