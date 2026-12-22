package com.thinkxecai.evaluation;

import com.thinkxecai.evaluation.metric.SetScores;
import com.thinkxecai.model.ChatMessageMetadata;
import com.thinkxecai.model.ChatMessageRole;
import com.thinkxecai.model.RetrievalLogEntry;
import com.thinkxecai.model.TokenUsage;
import com.thinkxecai.model.ToolFailureKind;
import com.thinkxecai.model.ToolResponseMetadata;
import com.thinkxecai.model.dto.ChatMessageDTO;
import com.thinkxecai.rag.retrieval.RetrievedChunk;
import jakarta.annotation.Nullable;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * What an agent's run of one case returned and used, read from its session alone (ADR 097).
 *
 * @param sections        the sections its knowledge tools or its fixed retrieval returned, in the order first
 *                        returned, each once
 * @param records         the evidence ids its data tools returned, in the order first returned, each once
 * @param modelCalls      the model's replies; the extraction call (ADR 096) is not one, as for the run's limits
 * @param toolCalls       the tool calls those replies asked for
 * @param maxPromptTokens the largest prompt of one model call; null when no reply carries usage
 * @param totalTokens     over all model calls; null when no reply carries usage
 * @param toolResultChars the characters of all tool results
 */
record AgenticCaseScore(List<UUID> sections, List<String> records, int modelCalls, int toolCalls,
                        @Nullable Integer maxPromptTokens, @Nullable Integer totalTokens, int toolResultChars) {

    /**
     * @param messages the session's messages, oldest first
     * @param log      the session's retrieval log, oldest first
     * @param notice   the notice the run ended with; null when it ended without one
     */
    static AgenticCaseScore of(List<ChatMessageDTO> messages, List<RetrievalLogEntry> log, @Nullable String notice) {
        Set<UUID> sections = new LinkedHashSet<>();
        Set<String> records = new LinkedHashSet<>();
        for (RetrievalLogEntry entry : log) {
            switch (entry.kind()) {
                case KNOWLEDGE_TOOL, RETRIEVAL ->
                        entry.chunks().stream().map(RetrievedChunk::chunkId).forEach(sections::add);
                case DATA_TOOL -> records.addAll(entry.recordIds());
            }
        }
        int modelCalls = 0;
        int toolCalls = 0;
        int characters = 0;
        Integer maxPrompt = null;
        Integer total = null;
        for (int i = 0; i < messages.size(); i++) {
            ChatMessageDTO message = messages.get(i);
            ChatMessageMetadata metadata = message.getMetadata();
            if (message.getRole() == ChatMessageRole.TOOL) {
                characters += message.getContent().length();
            }
            // The question ask_user asked and the closing notice are saved as replies, but no model call made them.
            boolean question = metadata != null && metadata.askUser() != null;
            boolean closingNotice = i == messages.size() - 1 && metadata == null
                    && message.getContent().equals(notice);
            if (message.getRole() != ChatMessageRole.ASSISTANT || question || closingNotice) {
                continue;
            }
            modelCalls++;
            toolCalls += metadata == null || metadata.toolCalls() == null ? 0 : metadata.toolCalls().size();
            TokenUsage usage = metadata == null ? null : metadata.usage();
            if (usage != null) {
                maxPrompt = maxPrompt == null ? usage.promptTokens() : Math.max(maxPrompt, usage.promptTokens());
                total = (total == null ? 0 : total) + usage.totalTokens();
            }
        }
        return new AgenticCaseScore(List.copyOf(sections), List.copyOf(records), modelCalls, toolCalls, maxPrompt,
                total, characters);
    }

    /**
     * The tools that broke ({@code TOOL_ERROR}, such as a service that did not answer) and did not work again in the
     * run, in the order they broke. What they would have found is unknown, so a case with one is not measured.
     */
    static Set<String> brokenTools(List<ChatMessageDTO> messages) {
        Set<String> broken = new LinkedHashSet<>();
        for (ChatMessageDTO message : messages) {
            ToolResponseMetadata response = message.getMetadata() == null ? null : message.getMetadata().toolResponse();
            if (response == null) {
                continue;
            }
            if (response.failure() == ToolFailureKind.TOOL_ERROR) {
                broken.add(response.name());
            } else if (response.failure() == null || response.failure() == ToolFailureKind.TRUNCATED) {
                broken.remove(response.name());
            }
        }
        return broken;
    }

    /** Over all the sections returned; null when the case has no aligned document evidence. */
    @Nullable
    SetScores sectionScores(Set<UUID> relevant) {
        return relevant.isEmpty() ? null : SetScores.of(sections, relevant);
    }

    /** Over all the records returned; null when the case expects none. */
    @Nullable
    SetScores recordScores(Set<String> expected) {
        return expected.isEmpty() ? null : SetScores.of(records, expected);
    }

}
