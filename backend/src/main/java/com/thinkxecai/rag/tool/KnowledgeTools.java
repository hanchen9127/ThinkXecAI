package com.thinkxecai.rag.tool;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.agent.tool.ToolCallFailure;
import com.thinkxecai.datatool.DataToolArguments;
import com.thinkxecai.datatool.DataToolParameter;
import com.thinkxecai.datatool.DataToolParameter.Type;
import com.thinkxecai.model.ToolFailureKind;
import com.thinkxecai.model.entity.DocumentEntity;
import com.thinkxecai.model.entity.DocumentSummaryEntity;
import com.thinkxecai.rag.retrieval.HybridRetrieval;
import com.thinkxecai.rag.retrieval.MetadataFilter;
import com.thinkxecai.rag.retrieval.RetrievalRequest;
import com.thinkxecai.rag.retrieval.RetrievalStrategyRegistry;
import com.thinkxecai.rag.retrieval.RetrievedChunk;
import com.thinkxecai.rag.retrieval.SectionReader;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.DefaultToolDefinition;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.execution.ToolExecutionException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The four knowledge tools of a mode that lets the model retrieve by itself: search, read around a section, read a
 * document, and list documents, each over the run's knowledge bases only ({@link KnowledgeScope}). Arguments are
 * checked as the data tools' are, so a wrong one is {@code INVALID_ARGUMENTS} told to the model; a search that fails
 * in a stage is {@code TOOL_ERROR}. A call that returned puts its entry in the run's {@link KnowledgeToolLog}.
 * A result names each document once and refers to sections the run already returned (ADR 098).
 */
@Component
public class KnowledgeTools {

    public static final String SEARCH = "knowledgeSearch";
    public static final String NEIGHBOURS = "readNeighbours";
    public static final String DOCUMENT = "readDocument";
    public static final String DOCUMENTS = "listDocuments";

    /** The most sections a document read returns. */
    private static final int DOCUMENT_CAP = 30;
    /** The most documents a list returns. */
    private static final int DOCUMENTS_CAP = 50;
    /** The widest window on either side of a section. */
    private static final int MAX_WINDOW = 2;

    /** What a list says of a document's front matter: its title and the fields {@link MetadataFilter} reads. */
    private static final List<String> LISTED_METADATA = List.of("title", "doc_type", "effective_from", "effective_to",
            "api_versions", "error_codes");

    private static final List<DataToolParameter> FILTERS = List.of(
            DataToolParameter.optional("knowledgeBaseIds", Type.TEXTS,
                    "Knowledge-base ids from your instructions to search. Default: all of yours."),
            DataToolParameter.optional("effectiveAt", Type.DATE,
                    "Only documents in force on this date (front matter effective_from / effective_to)."),
            DataToolParameter.optional("apiVersion", Type.TEXT, "Only documents that cover this API version."),
            DataToolParameter.optional("docTypes", Type.TEXTS, "Only documents of one of these doc_type values."),
            DataToolParameter.optional("errorCodes", Type.TEXTS, "Only documents that list one of these error codes."));

    private final RetrievalStrategyRegistry strategies;
    private final SectionReader reader;
    private final ObjectMapper objectMapper;
    private final int k;
    private final List<ToolCallback> callbacks;

    public KnowledgeTools(RetrievalStrategyRegistry strategies, SectionReader reader, ObjectMapper objectMapper,
                          @Value("${thinkxecai.rag.hybrid.k}") int k) {
        this.strategies = strategies;
        this.reader = reader;
        this.objectMapper = objectMapper;
        this.k = k;
        List<DataToolParameter> search = new ArrayList<>();
        search.add(DataToolParameter.required("query", Type.QUERY, "What to search for, in words."));
        search.addAll(FILTERS);
        this.callbacks = List.of(
                new Callback(SEARCH, "Search your knowledge bases by meaning and keywords. Returns the " + k
                        + " best sections, best first. A section's doc is the number of its document in documents."
                        + " A section marked alreadyReturned comes without content: its text is in an earlier result of"
                        + " this run, under the same sectionId. The reads answer in the same form.", search,
                        this::search),
                new Callback(NEIGHBOURS, "Read the sections just before and after one section of a document, in"
                        + " document order.", List.of(
                        DataToolParameter.required("sectionId", Type.ID, "A sectionId from a search or a read."),
                        DataToolParameter.optional("before", Type.INTEGER, "Sections before it, 0 to 2. Default: 1."),
                        DataToolParameter.optional("after", Type.INTEGER, "Sections after it, 0 to 2. Default: 1.")),
                        this::neighbours),
                new Callback(DOCUMENT, "Read a whole document: its front matter and its sections in order, at most "
                        + DOCUMENT_CAP + ".", List.of(
                        DataToolParameter.required("documentId", Type.ID, "A documentId from a search or a list.")),
                        this::document),
                new Callback(DOCUMENTS, "List the documents of your knowledge bases by name, at most "
                        + DOCUMENTS_CAP + ", with their title, type, effective dates, API versions and error codes.",
                        FILTERS, this::documents));
    }

    /** The four tools; the same instances serve every run, which gives each call its scope and log. */
    public List<ToolCallback> callbacks() {
        return callbacks;
    }

    private Result search(DataToolArguments arguments, KnowledgeScope scope, ReturnedSections returned) {
        List<UUID> kbIds = knowledgeBases(arguments, scope);
        MetadataFilter filter = filter(arguments);
        String query = arguments.text("query");
        List<RetrievedChunk> found = strategies.get(HybridRetrieval.NAME)
                .retrieve(new RetrievalRequest(query, kbIds, filter, k));
        Map<String, Object> answer = new LinkedHashMap<>();
        putSections(answer, new LinkedHashMap<>(), found, returned);
        if (found.isEmpty()) {
            answer.put("note", "No sections");
        }
        return new Result(answer, true, HybridRetrieval.NAME, query, filter, kbIds, found, false);
    }

    private Result neighbours(DataToolArguments arguments, KnowledgeScope scope, ReturnedSections returned) {
        UUID sectionId = id(arguments, "sectionId", "a sectionId from a search or a read");
        int before = window(arguments, "before");
        int after = window(arguments, "after");
        List<RetrievedChunk> sections = reader.neighbours(scope.knowledgeBaseIds(), sectionId, before, after);
        if (sections.isEmpty()) {
            throw invalid("No section " + sectionId + " in this agent's knowledge bases.");
        }
        Map<String, Object> answer = new LinkedHashMap<>();
        putSections(answer, new LinkedHashMap<>(), sections, returned);
        return new Result(answer, true, null, json(ordered("sectionId", sectionId, "before", before, "after", after)),
                MetadataFilter.NONE, List.of(sections.get(0).kbId()), sections, false);
    }

    private Result document(DataToolArguments arguments, KnowledgeScope scope, ReturnedSections returned) {
        UUID documentId = id(arguments, "documentId", "a documentId from a search or a list");
        DocumentEntity document = reader.documentIn(scope.knowledgeBaseIds(), documentId);
        if (document == null) {
            throw invalid("No document " + documentId + " in this agent's knowledge bases.");
        }
        List<RetrievedChunk> read = reader.document(scope.knowledgeBaseIds(), documentId, DOCUMENT_CAP + 1);
        boolean truncated = read.size() > DOCUMENT_CAP;
        List<RetrievedChunk> sections = truncated ? read.subList(0, DOCUMENT_CAP) : read;
        Map<String, Object> answer = new LinkedHashMap<>();
        answer.put("knowledgeBaseId", document.getKbId());
        answer.put("frontMatter", frontMatter(document.getSourceMetadata()));
        // Named here, so a document without sections still is.
        Map<UUID, Map<String, Object>> named = new LinkedHashMap<>();
        named.put(document.getId(), named(1, document.getId(), document.getName()));
        putSections(answer, named, sections, returned);
        answer.put("truncated", truncated);
        return new Result(answer, true, null, json(ordered("documentId", documentId)), MetadataFilter.NONE,
                List.of(document.getKbId()), sections, truncated);
    }

    private Result documents(DataToolArguments arguments, KnowledgeScope scope, ReturnedSections returned) {
        List<UUID> kbIds = knowledgeBases(arguments, scope);
        MetadataFilter filter = filter(arguments);
        List<DocumentSummaryEntity> listed = reader.documents(kbIds, filter, DOCUMENTS_CAP + 1);
        boolean truncated = listed.size() > DOCUMENTS_CAP;
        List<Map<String, Object>> documents = (truncated ? listed.subList(0, DOCUMENTS_CAP) : listed).stream()
                .map(this::summary)
                .toList();
        Map<String, Object> answer = new LinkedHashMap<>();
        answer.put("documents", documents);
        answer.put("truncated", truncated);
        if (documents.isEmpty()) {
            answer.put("note", "No documents");
        }
        return new Result(answer, false, null, json(arguments.values()), filter, kbIds, List.of(), truncated);
    }

    /** The given knowledge bases, each one of the run's, or all of the run's. */
    private static List<UUID> knowledgeBases(DataToolArguments arguments, KnowledgeScope scope) {
        List<String> given = arguments.texts("knowledgeBaseIds");
        if (given == null || given.isEmpty()) {
            return scope.knowledgeBaseIds();
        }
        List<UUID> chosen = new ArrayList<>();
        for (String text : given) {
            UUID id = uuidOrNull(text);
            if (id == null || !scope.knowledgeBaseIds().contains(id)) {
                throw invalid("Unknown knowledge base: " + text + ". Use the ids listed in your instructions.");
            }
            if (!chosen.contains(id)) {
                chosen.add(id);
            }
        }
        return chosen;
    }

    private static MetadataFilter filter(DataToolArguments arguments) {
        return new MetadataFilter(arguments.date("effectiveAt"), arguments.text("apiVersion"),
                arguments.texts("docTypes"), arguments.texts("errorCodes"));
    }

    private static UUID id(DataToolArguments arguments, String name, String what) {
        UUID id = uuidOrNull(arguments.text(name));
        if (id == null) {
            throw invalid(name + " must be " + what + ".");
        }
        return id;
    }

    private static int window(DataToolArguments arguments, String name) {
        Integer given = arguments.number(name);
        if (given == null) {
            return 1;
        }
        if (given < 0 || given > MAX_WINDOW) {
            throw invalid(name + " must be from 0 to " + MAX_WINDOW + ".");
        }
        return given;
    }

    private static UUID uuidOrNull(String text) {
        try {
            return text == null ? null : UUID.fromString(text.strip());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * The sections in their order and, before them, their documents, each once under a number from 1. {@code named}
     * holds the documents already numbered, by id.
     */
    private static void putSections(Map<String, Object> answer, Map<UUID, Map<String, Object>> named,
                                    List<RetrievedChunk> chunks, ReturnedSections returned) {
        List<Map<String, Object>> sections = new ArrayList<>(chunks.size());
        for (RetrievedChunk chunk : chunks) {
            Map<String, Object> document = named.computeIfAbsent(chunk.documentId(),
                    id -> named(named.size() + 1, id, chunk.documentName()));
            sections.add(section(chunk, document.get("doc"), returned.contains(chunk.chunkId())));
        }
        answer.put("documents", List.copyOf(named.values()));
        answer.put("sections", sections);
    }

    private static Map<String, Object> named(int number, UUID documentId, String name) {
        return ordered("doc", number, "documentId", documentId, "document", name);
    }

    /**
     * A section as the model sees it, never its provenance or metadata (ADR 091). Its title is the last heading of
     * its path; a section stored without a path has its title as the path. One already returned has no content.
     */
    private static Map<String, Object> section(RetrievedChunk chunk, Object doc, boolean alreadyReturned) {
        List<String> path = chunk.headingPath().isEmpty() && chunk.title() != null
                ? List.of(chunk.title()) : chunk.headingPath();
        Map<String, Object> section = ordered("sectionId", chunk.chunkId(), "doc", doc, "headingPath", path);
        if (alreadyReturned) {
            section.put("alreadyReturned", true);
        } else {
            section.put("content", chunk.content());
        }
        return section;
    }

    private Map<String, Object> summary(DocumentSummaryEntity document) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("documentId", document.getId());
        summary.put("knowledgeBaseId", document.getKbId());
        summary.put("document", document.getName());
        summary.put("sections", document.getSectionCount());
        JsonNode frontMatter = frontMatter(document.getSourceMetadata());
        if (frontMatter != null) {
            for (String field : LISTED_METADATA) {
                JsonNode value = frontMatter.path(field);
                if (value.isContainerNode() ? !value.isEmpty() : !value.asText("").isBlank()) {
                    summary.put(field, value);
                }
            }
        }
        return summary;
    }

    private JsonNode frontMatter(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(raw);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("A stored front matter is not JSON", e);
        }
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("A knowledge tool value cannot be written as JSON", e);
        }
    }

    /** A map of the name-value pairs in their order, so a logged query always reads the same. */
    private static Map<String, Object> ordered(Object... pairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put((String) pairs[i], pairs[i + 1]);
        }
        return map;
    }

    private static ToolCallFailure invalid(String message) {
        return new ToolCallFailure(ToolFailureKind.INVALID_ARGUMENTS, message);
    }

    /** What a tool returned: the model's answer and what the log keeps. */
    private record Result(Map<String, Object> answer, boolean logged, String strategy, String query,
                          MetadataFilter filters, List<UUID> kbIds, List<RetrievedChunk> chunks, boolean truncated) {
    }

    @FunctionalInterface
    private interface Run {
        Result run(DataToolArguments arguments, KnowledgeScope scope, ReturnedSections returned);
    }

    /** One knowledge tool as the model calls it: the same steps for all four. */
    private final class Callback implements ToolCallback {

        private final List<DataToolParameter> parameters;
        private final ToolDefinition definition;
        private final Run run;

        private Callback(String name, String description, List<DataToolParameter> parameters, Run run) {
            this.parameters = List.copyOf(parameters);
            this.run = run;
            this.definition = DefaultToolDefinition.builder()
                    .name(name)
                    .description(description)
                    .inputSchema(json(DataToolArguments.schema(this.parameters, objectMapper)))
                    .build();
        }

        @Override
        public ToolDefinition getToolDefinition() {
            return definition;
        }

        /** A knowledge tool needs the run's scope, log and returned sections; without a context the call fails. */
        @Override
        public String call(String toolInput) {
            return call(toolInput, null);
        }

        @Override
        public String call(String toolInput, ToolContext toolContext) {
            try {
                KnowledgeScope scope = KnowledgeScope.from(toolContext);
                KnowledgeToolLog log = KnowledgeToolLog.from(toolContext);
                ReturnedSections returned = ReturnedSections.from(toolContext);
                DataToolArguments arguments = DataToolArguments.parse(toolInput, parameters, objectMapper);
                long started = System.nanoTime();
                Result result = run.run(arguments, scope, returned);
                int durationMs = (int) Math.min(Integer.MAX_VALUE, (System.nanoTime() - started) / 1_000_000);
                String answer = json(result.answer());
                log.put(new KnowledgeToolLog.Entry(definition.name(), result.logged(), result.strategy(),
                        result.query(), result.filters(), result.kbIds(), result.chunks(), result.truncated(),
                        durationMs));
                returned.add(result.chunks());
                return answer;
            } catch (ToolExecutionException e) {
                throw e;
            } catch (RuntimeException e) {
                throw new ToolExecutionException(definition, e);
            }
        }
    }

}
