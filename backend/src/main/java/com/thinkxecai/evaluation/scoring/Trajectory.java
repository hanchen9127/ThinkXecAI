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
 * How a case's run went, by rule from its stored trace (ADR 099 §5); no model is asked. Each is a count, and its share
 * is read from it.
 *
 * @param tools            the case's required tools, and how many of them were used
 * @param steps            the case's expected steps, and how many were completed; null while the conclusion waits for
 *                         a verdict
 * @param calls            the session's knowledge and data tool calls, and how many were wasted
 * @param onlySupportCases whether the answer rests only on support cases: it was given, every section returned is from
 *                         them, and no record was
 */
public record Trajectory(Count tools, @Nullable Count steps, Count calls, boolean onlySupportCases) {

    private static final Set<String> KNOWLEDGE_TOOLS = Set.of(KnowledgeTools.SEARCH, KnowledgeTools.NEIGHBOURS,
            KnowledgeTools.DOCUMENT, KnowledgeTools.DOCUMENTS);

    /**
     * Some of a whole.
     *
     * @param counted the part: used, completed or wasted
     */
    public record Count(int counted, int total) {

        /** The part's share of the whole; null over nothing. */
        @Nullable
        public Double share() {
            return total == 0 ? null : (double) counted / total;
        }

    }

    /**
     * What a case expects, and what its dataset's tools are called.
     *
     * @param requiredTools    the search tools of corpora ({@code search_<corpus>}) and the groups of data tools it
     *                         requires
     * @param hops             its expected steps
     * @param searchToolByKb   each knowledge base of the dataset, with its corpus's search tool
     * @param supportKbs       the knowledge bases of the support cases
     * @param operationByTool  each data tool's name, with its operation as a case names it
     */
    public record Expected(List<String> requiredTools, List<Hop> hops, Map<UUID, String> searchToolByKb,
                           Set<UUID> supportKbs, Map<String, String> operationByTool) {

        public Expected {
            requiredTools = List.copyOf(new LinkedHashSet<>(requiredTools));
            hops = List.copyOf(hops);
            searchToolByKb = Map.copyOf(searchToolByKb);
            supportKbs = Set.copyOf(supportKbs);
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
     * @param messages  the session's messages, oldest first
     * @param log       the session's retrieval log, oldest first
     * @param answered  whether the run ended with an answer
     * @param concluded whether the answer supports every required statement; null while a verdict waits. Read only
     *                  when the case has a conclusion
     */
    public static Trajectory of(Expected expected, List<ChatMessageDTO> messages, List<RetrievalLogEntry> log,
                                boolean answered, @Nullable Boolean concluded) {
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
                        onlySupport &= expected.supportKbs().contains(chunk.kbId());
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
        Count steps = steps(expected.hops(), used, lookedUp, concluded);
        Count calls = calls(expected, messages, foundSomethingNew);
        boolean flagged = answered && onlySupport && !sections.isEmpty() && records.isEmpty();
        return new Trajectory(tools, steps, calls, flagged);
    }

    @Nullable
    private static Count steps(List<Hop> hops, Set<String> used, Set<String> lookedUp, @Nullable Boolean concluded) {
        int completed = 0;
        for (Hop hop : hops) {
            if (hop.concludes() && concluded == null) {
                return null;
            }
            boolean done = used.containsAll(hop.tools()) && lookedUp.containsAll(hop.operations())
                    && (!hop.concludes() || concluded);
            completed += done ? 1 : 0;
        }
        return new Count(completed, hops.size());
    }

    /** A call is wasted when nothing it returned was new: it was refused, failed, or found only what was found. */
    private static Count calls(Expected expected, List<ChatMessageDTO> messages, Map<UUID, Boolean> foundSomethingNew) {
        int total = 0;
        int wasted = 0;
        for (ChatMessageDTO message : messages) {
            ToolResponseMetadata response = message.getMetadata() == null ? null : message.getMetadata().toolResponse();
            if (message.getRole() != ChatMessageRole.TOOL || response == null
                    || !(KNOWLEDGE_TOOLS.contains(response.name())
                    || expected.operationByTool().containsKey(response.name()))) {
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
