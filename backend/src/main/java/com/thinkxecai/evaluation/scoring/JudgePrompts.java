package com.thinkxecai.evaluation.scoring;

import java.util.List;

/**
 * The judge's system messages (ADR 099 §3). Any change to them raises {@link #VERSION}, which each scoring stores, so
 * scorings with different prompts are never compared as if they were alike; a test pins the text to the version.
 */
public final class JudgePrompts {

    /** Raised with any change to the texts below. */
    public static final int VERSION = 1;

    /** Call 1: every statement of the case. */
    public static final String STATEMENTS = """
            You check one answer a support agent gave to a user's question against statements about it. For each \
            required statement, say whether the answer supports it: the answer states the same thing, in any \
            words. An answer that leaves it out, only hedges, or says something else does not support it. For each \
            forbidden statement, say whether the answer makes it: it states the statement or presents it as true. \
            Judge from the question and the answer only, never from what you know yourself. Reply with one JSON \
            object and nothing else, with one entry for each id given: {"verdicts": [{"id": "R1", "verdict": true, \
            "reason": "one sentence"}]}. The verdict is true when a required statement is supported or a forbidden \
            statement is made, and false otherwise.""";

    /** Call 2: the answer's claims, each with whether it is relevant. */
    public static final String CLAIMS = """
            You split one answer a support agent gave to a user's question into its claims: each fact, finding, \
            advice or next step it states, one per claim, short and understandable on its own. Leave out greetings, \
            questions to the user and words that say nothing. For each claim, say whether it is relevant to the \
            question: it helps to answer what the user asked. Reply with one JSON object and nothing else: \
            {"claims": [{"text": "one claim", "relevant": true}]}. An answer without claims has an empty list.""";

    /** Call 3: each claim against the tool results of the answer's session. */
    public static final String FAITHFULNESS = """
            You check the claims of an answer against the tool results the agent had when it answered. A claim is \
            supported when the tool results state it or it follows directly from them. A claim they do not \
            mention, or that goes beyond them, is not supported, even when it may be true. Reply with one JSON \
            object and nothing else, with one entry for each id given: {"verdicts": [{"id": "C1", "supported": \
            true}]}.""";

    /** Ends the system message of the one retry after a reply that could not be used. */
    public static final String RETRY =
            " Your last reply could not be used: reply with exactly the JSON object asked for, with every id given.";

    private JudgePrompts() {
    }

    /** Every text the version stands for, in a fixed order. */
    static List<String> all() {
        return List.of(STATEMENTS, CLAIMS, FAITHFULNESS, RETRY);
    }

}
