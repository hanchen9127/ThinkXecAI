package com.thinkxecai.agent;

import com.thinkxecai.agent.tool.RunClock;
import com.thinkxecai.model.dto.KnowledgeBaseDTO;
import org.springframework.ai.chat.messages.SystemMessage;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.stream.Collectors;

/**
 * The one system message of a run (ADR 041): the agent's own system prompt, then the decision
 * guidance of the starting design (in English), the run's time (ADR 073), an Agentic run's case conditions (ADR 096),
 * the agent's knowledge bases, and the
 * RAG mode's guidance on how knowledge reaches it (ADR 069). One message because Spring AI's Gemini model allows only one
 * system message per prompt. Built per run and never stored.
 */
public final class RuntimeInstructions {

    static final String GUIDANCE = """
            You are the decision module of an agent and must complete the user's whole request.

            Principles:
            1. Read the user's original request carefully and make sure every part of it gets done.
            2. Give your final answer only when the whole request is complete.
            3. When information is missing, get it with the available tools before asking the user.
            4. The user sees only your text, never tool results: write your final answer as text, and call
               terminate only in the message that contains it.

            Decide the next action from the conversation so far. If a tool is needed, call it.""";

    static final String NO_KNOWLEDGE_BASES = "You have no knowledge bases.";
    static final String KNOWLEDGE_BASES = "Your knowledge bases:";

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private RuntimeInstructions() {
    }

    /**
     * @param modeGuidance the RAG mode's part, after the knowledge-base list; blank for none
     * @param runClock     the run's clock; the message is built once per run, so every model call states one time
     */
    public static SystemMessage systemMessage(String systemPrompt, List<KnowledgeBaseDTO> knowledgeBases,
                                              String modeGuidance, RunClock runClock) {
        return systemMessage(systemPrompt, knowledgeBases, modeGuidance, runClock, null);
    }

    /** @param conditions the case-conditions block after the time line; null for a mode that keeps none */
    public static SystemMessage systemMessage(String systemPrompt, List<KnowledgeBaseDTO> knowledgeBases,
                                              String modeGuidance, RunClock runClock, String conditions) {
        StringBuilder text = new StringBuilder();
        if (systemPrompt != null && !systemPrompt.isBlank()) {
            text.append(systemPrompt.strip()).append("\n\n");
        }
        text.append(GUIDANCE).append("\n\n")
                .append(timeLine(runClock)).append("\n\n");
        if (conditions != null) {
            text.append(conditions).append("\n\n");
        }
        text.append(knowledgeBaseSection(knowledgeBases, modeGuidance));
        return new SystemMessage(text.toString());
    }

    /** {@code The current time is 2026-12-03 14:05 (Australia/Sydney).} */
    static String timeLine(RunClock runClock) {
        return "The current time is " + runClock.time().format(TIME) + " (" + runClock.zone().getId() + ").";
    }

    private static String knowledgeBaseSection(List<KnowledgeBaseDTO> knowledgeBases, String modeGuidance) {
        if (knowledgeBases.isEmpty()) {
            // A mode with guidance for a run without knowledge bases (Agentic's rules of evidence) still gives it.
            return modeGuidance == null || modeGuidance.isBlank() ? NO_KNOWLEDGE_BASES
                    : NO_KNOWLEDGE_BASES + "\n\n" + modeGuidance;
        }
        String list = knowledgeBases.stream()
                .map(kb -> "- " + kb.getId() + ": " + oneLine(kb.getName())
                        + (kb.getDescription() == null || kb.getDescription().isBlank() ? ""
                        : " — " + oneLine(kb.getDescription())))
                .collect(Collectors.joining("\n"));
        String section = KNOWLEDGE_BASES + "\n" + list;
        return modeGuidance == null || modeGuidance.isBlank() ? section : section + "\n" + modeGuidance;
    }

    /** Keeps one entry per line, so a description cannot start what looks like another entry. */
    private static String oneLine(String text) {
        return text == null ? "" : text.strip().replaceAll("\\s+", " ");
    }

}
