package com.thinkxecai.rag.mode;

/**
 * How many model calls and tool calls one run of a mode may make, besides the step cap (ADR 095).
 *
 * @param maxModelCalls at least 2, so a run that used tools still has a call left to answer
 * @param maxToolCalls  at least 1
 */
public record RunLimits(int maxModelCalls, int maxToolCalls) {

    public RunLimits {
        if (maxModelCalls < 2 || maxToolCalls < 1) {
            throw new IllegalArgumentException("Limits too low: " + maxModelCalls + " model calls, " + maxToolCalls
                    + " tool calls");
        }
    }

}
