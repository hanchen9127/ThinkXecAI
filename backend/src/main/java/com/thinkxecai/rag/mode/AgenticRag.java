package com.thinkxecai.rag.mode;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.agent.AgentLimits;
import com.thinkxecai.agent.AskUserTool;
import com.thinkxecai.rag.retrieval.HybridRetrieval;
import com.thinkxecai.rag.tool.KnowledgeTools;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Agentic: no fixed retrieval; the model searches, reads around what it found, reads whole documents and looks up
 * records itself, with the knowledge tools and the agent's data tool packs, within the run limits of ADR 095. It keeps
 * the session's case conditions and asks the user with {@code ask_user} (ADR 096).
 */
@Component
public class AgenticRag implements RagMode {

    public static final String NAME = "AGENTIC";

    static final String MODEL_CALLS_SETTING = "thinkxecai.rag.agentic.max-model-calls";
    static final String TOOL_CALLS_SETTING = "thinkxecai.rag.agentic.max-tool-calls";

    /** With knowledge bases, after their list: how to search. Public for the runtime's tests in {@code agent}. */
    public static final String SEARCH_GUIDANCE = """
            Search these knowledge bases with your tools; no sections are attached to the question. Plan which \
            documents and records the question needs. Search, check what you found, and search again or read the \
            neighbouring sections or the whole document where it is not enough.""";

    /** Always: the rules of evidence (mission, owner 2026-11-24). Public for the runtime's tests in {@code agent}. */
    public static final String EVIDENCE_GUIDANCE = """
            Rules of evidence:
            - Only what a tool returned is verified fact. What the user said is input to check, not fact.
            - Never guess an id. Look it up first, and use the value a tool returned.
            - A lookup that finds no records is part of your conclusion, not a failure.
            - Answer with your conclusion first, then the records and documents it rests on, then what is still \
            unconfirmed.
            - If you need a fact that no tool can give, such as the account or the environment, make the queries \
            you can make without it, then ask the user for it with ask_user instead of guessing.
            - The case conditions are what the user has said so far. Do not use an id the conditions list as \
            cleared.""";

    private final KnowledgeTools knowledgeTools;
    private final AskUserTool askUser;
    private final RunLimits limits;

    public AgenticRag(KnowledgeTools knowledgeTools, ObjectMapper objectMapper,
                      @Value("${" + MODEL_CALLS_SETTING + "}") int maxModelCalls,
                      @Value("${" + TOOL_CALLS_SETTING + "}") int maxToolCalls) {
        if (maxModelCalls < 2 || maxModelCalls > AgentLimits.MAX_STEPS) {
            throw new IllegalStateException(MODEL_CALLS_SETTING + " must be between 2 and " + AgentLimits.MAX_STEPS
                    + ", got " + maxModelCalls);
        }
        if (maxToolCalls < 1) {
            throw new IllegalStateException(TOOL_CALLS_SETTING + " must be at least 1, got " + maxToolCalls);
        }
        this.knowledgeTools = knowledgeTools;
        this.askUser = new AskUserTool(objectMapper);
        this.limits = new RunLimits(maxModelCalls, maxToolCalls);
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String label() {
        return "Agentic";
    }

    @Override
    public String description() {
        return "Searches, reads and looks up records by itself, as often as it needs, before it answers.";
    }

    @Override
    public int order() {
        return 30;
    }

    @Override
    public Set<String> strategies() {
        return Set.of(HybridRetrieval.NAME);
    }

    @Override
    public Optional<RetrievalPlan> plan(RagContext context) {
        return Optional.empty();
    }

    @Override
    public List<ToolCallback> retrievalTools(RagContext context) {
        List<ToolCallback> tools = new ArrayList<>(context.hasKnowledgeBases() ? knowledgeTools.callbacks() : List.of());
        tools.add(askUser);
        return List.copyOf(tools);
    }

    @Override
    public String guidance(RagContext context) {
        return context.hasKnowledgeBases() ? SEARCH_GUIDANCE + "\n\n" + EVIDENCE_GUIDANCE : EVIDENCE_GUIDANCE;
    }

    @Override
    public boolean offersDataToolPacks() {
        return true;
    }

    @Override
    public Optional<RunLimits> limits() {
        return Optional.of(limits);
    }

    @Override
    public boolean keepsConditions() {
        return true;
    }

    /** The run's {@code ask_user}, to read the question of a call that succeeded. */
    public AskUserTool askUser() {
        return askUser;
    }

}
