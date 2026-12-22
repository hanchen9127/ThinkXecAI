package com.thinkxecai.evaluation.scoring;

import com.thinkxecai.datatool.DataTool;
import com.thinkxecai.model.ChatMessageRole;
import com.thinkxecai.model.RetrievalLogEntry;
import com.thinkxecai.model.ToolResponseMetadata;
import com.thinkxecai.model.dto.ChatMessageDTO;
import com.thinkxecai.rag.retrieval.RetrievedChunk;
import com.thinkxecai.rag.tool.KnowledgeTools;
import jakarta.annotation.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * How a case's run went, by rule from its stored trace (ADR 099 §5); no model is asked. Each count is a
 * {@link Count}, and its share is read from it.
 *
 * @param tools            the case's required tools, and how many of them were used
 * @param steps            the case's expected steps, and how many were completed before the conclusion
 * @param calls            the session's knowledge and data tool calls, and how many were wasted
 * @param onlySupportCases whether the answer rests only on support cases: it was given, every section returned is from
 *                         them, and no record was; null when no corpus is known to hold them
 */
public record Trajectory(Count tools, Steps steps, Count calls, @Nullable Boolean onlySupportCases) {

    /**
     * A case's expected steps. The conclusion is complete when the answer supports every required statement, which a
     * verdict may settle later, so it is stored apart and the count is read with it.
     *
     * @param completed the steps completed that are not the conclusion
     * @param total     every step, the conclusion too
     * @param concludes whether one of the steps is the conclusion
     */
    public record Steps(int completed, int total, boolean concludes) {

        /**
         * The steps completed, given whether the answer supports every required statement; null while that waits,
         * when the case has a conclusion.
         */
        @Nullable
        public Count count(@Nullable Boolean concluded) {
            if (!concludes) {
                return new Count(completed, total);
            }
            return concluded == null ? null : new Count(completed + (concluded ? 1 : 0), total);
        }

    }

    private static final Set<String> KNOWLEDGE_TOOLS = Set.of(KnowledgeTools.SEARCH, KnowledgeTools.NEIGHBOURS,
            KnowledgeTools.DOCUMENT, KnowledgeTools.DOCUMENTS);

    /**
     * What a case expects, and what its dataset's tools are called.
     *
     * @param requiredTools    the search tools of corpora ({@code search_<corpus>}) and the groups of data tools it
     *                         requires
     * @param hops             its expected steps
     * @param searchToolByKb   each knowledge base of the dataset, with its corpus's search tool
     * @param supportKbs       the knowledge bases of the support cases; null when no corpus is known to hold them
     * @param operationByTool  each data tool's name, with its operation as a case names it
     */
    public record Expected(List<String> requiredTools, List<Hop> hops, Map<UUID, String> searchToolByKb,
                           @Nullable Set<UUID> supportKbs, Map<String, String> operationByTool) {

        public Expected {
            requiredTools = List.copyOf(new LinkedHashSet<>(requiredTools));
            hops = List.copyOf(hops);
            searchToolByKb = Map.copyOf(searchToolByKb);
            supportKbs = supportKbs == null ? null : Set.copyOf(supportKbs);
            operationByTool = Map.copyOf(operationByTool);
        }

    }

    /** Each tool's operation as a case names it: {@code <group>.<operation>}, by the tool's name. */
    public static Map<String, String> operations(List<DataTool> tools) {
        Map<String, String> operations = new LinkedHashMap<>();
        for (DataTool tool : tools) {
            if (operations.put(tool.name(), tool.group() + "." + tool.name()) != null) {
                throw new IllegalArgumentException("Two data tools are called " + tool.name());
            }
        }
        return operations;
    }

    /**
     * @param messages the session's messages, oldest first
     * @param log      the session's retrieval log, oldest first
     * @param answered whether the run ended with an answer
     */
    public static Trajectory of(Expected expected, List<ChatMessageDTO> messages, List<RetrievalLogEntry> log,
                                boolean answered) {
        Set<String> searched = new HashSet<>();
        Set<String> lookedUp = new HashSet<>();
        Set<UUID> sections = new HashSet<>();
        Set<String> records = new HashSet<>();
        boolean onlySupport = true;
        Map<UUID, Boolean> foundSomethingNew = new HashMap<>();
        for (RetrievalLogEntry entry : log) {
            boolean somethingNew = false;
            switch (entry.kind()) {
                case KNOWLEDGE_TOOL -> {
                    for (RetrievedChunk chunk : entry.chunks()) {
                        String tool = expected.searchToolByKb().get(chunk.kbId());
                        if (tool != null) {
                            searched.add(tool);
                        }
                        onlySupport &= expected.supportKbs() != null
                                && expected.supportKbs().contains(chunk.kbId());
                        somethingNew |= sections.add(chunk.chunkId());
                    }
                }
                case DATA_TOOL -> {
                    String operation = expected.operationByTool().get(entry.toolName());
                    if (operation != null) {
                        lookedUp.add(operation);
                    }
                    for (String record : entry.recordIds()) {
                        somethingNew |= records.add(record);
                    }
                }
                case RETRIEVAL -> {
                    continue;
                }
            }
            if (entry.toolMessageId() != null) {
                foundSomethingNew.merge(entry.toolMessageId(), somethingNew, Boolean::logicalOr);
            }
        }
        Set<String> groups = new HashSet<>();
        lookedUp.forEach(operation -> groups.add(operation.substring(0, operation.indexOf('.'))));
        Set<String> used = new HashSet<>(searched);
        used.addAll(groups);

        int toolsUsed = (int) expected.requiredTools().stream().filter(used::contains).count();
        Count tools = new Count(toolsUsed, expected.requiredTools().size());
        Steps steps = steps(expected.hops(), used, lookedUp);
        Count calls = calls(expected, messages, foundSomethingNew);
        Boolean flagged = expected.supportKbs() == null ? null
                : answered && onlySupport && !sections.isEmpty() && records.isEmpty();
        return new Trajectory(tools, steps, calls, flagged);
    }

    /** Whether a tool's call can return a section or a record: a knowledge tool, or one of the dataset's data tools. */
    public static boolean retrieves(Expected expected, String toolName) {
        return KNOWLEDGE_TOOLS.contains(toolName) || expected.operationByTool().containsKey(toolName);
    }

    private static Steps steps(List<Hop> hops, Set<String> used, Set<String> lookedUp) {
        int completed = 0;
        boolean concludes = false;
        for (Hop hop : hops) {
            if (hop.concludes()) {
                concludes = true;
            } else if (used.containsAll(hop.tools()) && lookedUp.containsAll(hop.operations())) {
                completed++;
            }
        }
        return new Steps(completed, hops.size(), concludes);
    }

    /** A call is wasted when nothing it returned was new: it was refused, failed, or found only what was found. */
    private static Count calls(Expected expected, List<ChatMessageDTO> messages, Map<UUID, Boolean> foundSomethingNew) {
        int total = 0;
        int wasted = 0;
        for (ChatMessageDTO message : messages) {
            ToolResponseMetadata response = message.getMetadata() == null ? null : message.getMetadata().toolResponse();
            if (message.getRole() != ChatMessageRole.TOOL || response == null
                    || !retrieves(expected, response.name())) {
                continue;
            }
            total++;
            if (!Objects.equals(foundSomethingNew.get(message.getId()), Boolean.TRUE)) {
                wasted++;
            }
        }
        return new Count(wasted, total);
    }

}
