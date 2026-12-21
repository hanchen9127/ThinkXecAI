package com.thinkxecai.rag.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.agent.tool.ToolCallFailure;
import com.thinkxecai.datatool.DataToolParameter;
import com.thinkxecai.mapper.ChunkMapper;
import com.thinkxecai.model.ToolFailureKind;
import com.thinkxecai.model.entity.ChunkEntity;
import com.thinkxecai.rag.retrieval.MetadataFilter;
import com.thinkxecai.rag.retrieval.Reranker;
import com.thinkxecai.rag.retrieval.RetrievedChunk;
import com.thinkxecai.rag.retrieval.SectionReader;
import com.thinkxecai.service.ServiceTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.execution.ToolExecutionException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The four knowledge tools on the database (knowledge-tools spec): called as the runtime calls them, with the run's
 * scope and log in the tool context; a mocked embedding model and a re-ranker that keeps the fused order.
 */
@TestPropertySource(properties = {"thinkxecai.rag.hybrid.k=10", "thinkxecai.rag.hybrid.rerank-candidates=20"})
class KnowledgeToolsTest extends ServiceTestSupport {

    @Autowired
    private KnowledgeTools knowledgeTools;

    @Autowired
    private ChunkMapper chunkMapper;

    @Autowired
    private SectionReader reader;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private EmbeddingModel embeddingModel;

    @MockitoBean
    private Reranker reranker;

    /** Matches no section's words, so the distance alone orders the result. */
    private static final String NO_KEYWORD = "{\"query\": \"zebra\"}";

    private final KnowledgeToolLog log = new KnowledgeToolLog();
    private final ReturnedSections returned = new ReturnedSections();
    private UUID docs;
    private UUID other;
    private UUID guide;
    private UUID codes;
    private UUID manual;
    private UUID secret;
    private final List<UUID> guideSections = new ArrayList<>();

    @BeforeEach
    void knowledgeBases() {
        when(embeddingModel.embed(anyString())).thenReturn(unitVector(0f));
        when(reranker.rerank(anyString(), any(), anyInt())).thenAnswer(call ->
                keepOrder(call.getArgument(1), call.getArgument(2)));
        docs = insertKnowledgeBase("Docs");
        other = insertKnowledgeBase("Other");
        guide = document(docs, "retry-guide.md", "{\"doc_type\": \"runbook\"}");
        for (int i = 1; i <= 14; i++) {
            guideSections.add(section(docs, guide, i, "Step " + i, "Retry step " + i + ".", 0.01f * i));
        }
        codes = document(docs, "codes.md", "{\"doc_type\": \"error_reference\", \"error_codes\": [\"ERR_1\"]}");
        section(docs, codes, 1, "Codes", "ERR_1 means retry later.", 0.5f);
        manual = document(docs, "manual.md", null);
        for (int i = 1; i <= 45; i++) {
            section(docs, manual, i, "Part " + i, "Manual part " + i + ".", 0.9f);
        }
        secret = document(other, "secret.md", null);
        section(other, secret, 1, "Secret", "Retry secret.", 0.02f);
        recordTestIdentity(docs);
        recordTestIdentity(other);
    }

    // Scenario: A search over all knowledge bases
    @Test
    void aSearchCoversEveryKnowledgeBaseOfTheRunAndRanksFromOne() throws Exception {
        JsonNode answer = call(KnowledgeTools.SEARCH, "{\"query\": \"retry\"}", docs, other);

        List<JsonNode> sections = list(answer.get("sections"));
        assertThat(sections).hasSize(10);
        assertThat(names(answer)).contains("secret.md");
        KnowledgeToolLog.Entry entry = log.take();
        assertThat(entry.logged()).isTrue();
        assertThat(entry.strategy()).isEqualTo("hybrid");
        assertThat(entry.query()).isEqualTo("retry");
        assertThat(entry.kbIds()).containsExactly(docs, other);
        assertThat(entry.chunks()).hasSize(10).allSatisfy(chunk -> assertThat(chunk.provenance()).isNotNull());
        assertThat(entry.chunks()).extracting(RetrievedChunk::rank)
                .containsExactlyElementsOf(IntStream.rangeClosed(1, 10).boxed().toList());
        assertThat(ids(answer)).isEqualTo(entry.chunks().stream().map(chunk -> chunk.chunkId().toString()).toList());
    }

    // Scenario: A filtered search
    @Test
    void aFilteredSearchReturnsOnlyMatchingDocuments() throws Exception {
        JsonNode answer = call(KnowledgeTools.SEARCH, "{\"query\": \"retry\", \"docTypes\": [\"runbook\"]}", docs);

        assertThat(answer.get("sections")).isNotEmpty();
        assertThat(list(answer.get("documents"))).singleElement()
                .satisfies(document -> assertThat(document.get("documentId").asText()).isEqualTo(guide.toString()));
        assertThat(log.take().filters()).isEqualTo(new MetadataFilter(null, null, List.of("runbook"), List.of()));
    }

    @Test
    void theItemsOfAListAreTrimmed() throws Exception {
        call(KnowledgeTools.SEARCH, "{\"query\": \"retry\", \"docTypes\": [\" runbook \"]}", docs);

        assertThat(log.take().filters()).isEqualTo(new MetadataFilter(null, null, List.of("runbook"), List.of()));
    }

    @Test
    void anItemIsMeasuredAfterItIsTrimmed() throws Exception {
        String item = " " + "r".repeat(DataToolParameter.MAX_TEXT) + " ";
        call(KnowledgeTools.SEARCH, "{\"query\": \"retry\", \"docTypes\": [\"" + item + "\"]}", docs);

        assertThat(log.take().filters().docTypes()).containsExactly("r".repeat(DataToolParameter.MAX_TEXT));
    }

    // Scenario: A search over chosen knowledge bases
    @Test
    void aSearchOverChosenKnowledgeBasesReadsOnlyThose() throws Exception {
        JsonNode answer = call(KnowledgeTools.SEARCH,
                "{\"query\": \"retry\", \"knowledgeBaseIds\": [\"" + other + "\"]}", docs, other);

        assertThat(names(answer)).containsExactly("secret.md");
        assertThat(log.take().kbIds()).containsExactly(other);
    }

    // Scenario: A knowledge base the agent does not have
    @Test
    void aKnowledgeBaseOutsideTheRunIsRefusedAndNothingIsSearched() {
        assertFailure(KnowledgeTools.SEARCH, "{\"query\": \"retry\", \"knowledgeBaseIds\": [\"" + other + "\"]}",
                "Unknown knowledge base: " + other + ". Use the ids listed in your instructions.", docs);
        verify(embeddingModel, never()).embed(anyString());
        assertThat(log.take()).isNull();
    }

    // Scenario: The re-ranker is down
    @Test
    void aFailingStageIsAToolError() {
        doThrow(new IllegalStateException("down")).when(reranker).rerank(anyString(), any(), anyInt());

        assertThatThrownBy(() -> call(KnowledgeTools.SEARCH, "{\"query\": \"retry\"}", docs))
                .isInstanceOf(ToolExecutionException.class)
                .satisfies(e -> assertThat(e.getCause()).isNotInstanceOf(ToolCallFailure.class));
        assertThat(log.take()).isNull();
    }

    // Scenario: Nothing matches
    @Test
    void nothingMatchingIsASuccessWithNoSections() throws Exception {
        JsonNode answer = call(KnowledgeTools.SEARCH, "{\"query\": \"retry\", \"docTypes\": [\"none\"]}", docs);

        assertThat(answer.get("sections")).isEmpty();
        assertThat(answer.get("note").asText()).isEqualTo("No sections");
        assertThat(log.take().chunks()).isEmpty();
    }

    // Scenario: The fields of a hit
    @Test
    void aHitCarriesItsIdsAndTextButNoProvenance() throws Exception {
        JsonNode hit = call(KnowledgeTools.SEARCH, "{\"query\": \"retry\"}", docs).get("sections").get(0);

        assertThat(fields(hit)).containsExactly("sectionId", "doc", "headingPath", "content");
    }

    // Scenario: Two sections of one document
    @Test
    void eachDocumentIsNamedOnceAndNumberedInOrderOfAppearance() throws Exception {
        UUID kb = insertKnowledgeBase("Pair");
        UUID a = document(kb, "a.md", null);
        UUID b = document(kb, "b.md", "{\"doc_type\": \"runbook\"}");
        interleaved(kb, a, b);

        JsonNode answer = call(KnowledgeTools.SEARCH, NO_KEYWORD, kb);

        assertThat(answer.get("documents")).isEqualTo(objectMapper.readTree("""
                [{"doc": 1, "documentId": "%s", "document": "a.md"}, {"doc": 2, "documentId": "%s", "document": "b.md"}]
                """.formatted(a, b)));
        assertThat(list(answer.get("sections"))).extracting(section -> section.get("doc").asInt())
                .containsExactly(1, 2, 1);
    }

    @Test
    void aSectionStoredWithoutAHeadingPathHasItsTitleAsThePath() throws Exception {
        jdbcTemplate.update("UPDATE chunk_bge_m3 SET heading_path = NULL WHERE doc_id = ?", guide);
        jdbcTemplate.update("UPDATE chunk_bge_m3 SET title = NULL WHERE id = ?", guideSections.get(1));

        List<JsonNode> sections = list(call(KnowledgeTools.DOCUMENT, "{\"documentId\": \"" + guide + "\"}", docs)
                .get("sections"));

        assertThat(sections.get(0).get("headingPath")).isEqualTo(objectMapper.readTree("[\"Step 1\"]"));
        assertThat(sections.get(1).get("headingPath")).isEmpty();
    }

    // Scenarios: A document read after a search; The log keeps every section
    @Test
    void aSectionReturnedBeforeInTheRunIsAReferenceInItsPlace() throws Exception {
        UUID third = guideSections.get(2);
        call(KnowledgeTools.NEIGHBOURS, "{\"sectionId\": \"" + third + "\", \"before\": 0, \"after\": 0}", docs);
        log.take();

        JsonNode answer = call(KnowledgeTools.DOCUMENT, "{\"documentId\": \"" + guide + "\"}", docs);

        assertThat(ids(answer)).isEqualTo(guideSections.stream().map(UUID::toString).toList());
        List<JsonNode> sections = list(answer.get("sections"));
        assertThat(sections.get(2)).isEqualTo(objectMapper.readTree("""
                {"sectionId": "%s", "doc": 1, "headingPath": ["Step 3"], "alreadyReturned": true}
                """.formatted(third)));
        sections.remove(2);
        assertThat(sections).allSatisfy(section -> {
            assertThat(section.get("content").asText()).startsWith("Retry step");
            assertThat(section.has("alreadyReturned")).isFalse();
        });
        assertThat(log.take().chunks()).hasSize(14)
                .allSatisfy(chunk -> assertThat(chunk.content()).startsWith("Retry step"));
    }

    // Scenario: A second search finds the same section
    @Test
    void aSecondSearchRefersToWhatTheFirstReturnedAndKeepsItsRank() throws Exception {
        UUID kb = insertKnowledgeBase("Pair");
        interleaved(kb, document(kb, "a.md", null), document(kb, "b.md", "{\"doc_type\": \"runbook\"}"));
        JsonNode first = call(KnowledgeTools.SEARCH, "{\"query\": \"zebra\", \"docTypes\": [\"runbook\"]}", kb);

        JsonNode second = call(KnowledgeTools.SEARCH, NO_KEYWORD, kb);

        assertThat(titles(second)).containsExactly("A1", "B1", "A2");
        assertThat(ids(first)).containsExactly(ids(second).get(1));
        assertThat(list(second.get("sections"))).extracting(section -> section.has("alreadyReturned"))
                .containsExactly(false, true, false);
        assertThat(list(second.get("sections"))).extracting(section -> section.has("content"))
                .containsExactly(true, false, true);
        assertThat(log.take().chunks().get(1).rank()).isEqualTo(2);
    }

    // A section already returned in the run: a call that failed returned nothing
    @Test
    void aSearchThatFailedReturnedNothing() throws Exception {
        doThrow(new IllegalStateException("down")).when(reranker).rerank(anyString(), any(), anyInt());
        assertThatThrownBy(() -> call(KnowledgeTools.SEARCH, "{\"query\": \"retry\"}", docs))
                .isInstanceOf(ToolExecutionException.class);

        assertThat(list(call(KnowledgeTools.DOCUMENT, "{\"documentId\": \"" + guide + "\"}", docs).get("sections")))
                .allSatisfy(section -> assertThat(section.has("content")).isTrue());
    }

    @Test
    void aDocumentWithoutSectionsIsStillNamed() throws Exception {
        UUID empty = document(docs, "empty.md", null);

        JsonNode answer = call(KnowledgeTools.DOCUMENT, "{\"documentId\": \"" + empty + "\"}", docs);

        assertThat(names(answer)).containsExactly("empty.md");
        assertThat(answer.get("sections")).isEmpty();
    }

    // A failed search goes back to the model
    @Test
    void aBlankQueryOrAMalformedDateIsRefused() {
        assertFailure(KnowledgeTools.SEARCH, "{\"query\": \" \"}", "query must not be blank.", docs);
        assertFailure(KnowledgeTools.SEARCH, "{\"query\": \"retry\", \"effectiveAt\": \"03/01/2026\"}",
                "effectiveAt must be an ISO 8601 date, for example 2026-03-01.", docs);
    }

    // Scenario: The default window
    @Test
    void neighboursAreOneEachSideByDefault() throws Exception {
        JsonNode answer = call(KnowledgeTools.NEIGHBOURS, "{\"sectionId\": \"" + guideSections.get(5) + "\"}", docs);

        assertThat(titles(answer)).containsExactly("Step 5", "Step 6", "Step 7");
        assertThat(list(answer.get("documents"))).singleElement()
                .satisfies(document -> assertThat(document.get("documentId").asText()).isEqualTo(guide.toString()));
        KnowledgeToolLog.Entry entry = log.take();
        assertThat(entry.strategy()).isNull();
        assertThat(entry.query()).isEqualTo("{\"sectionId\":\"" + guideSections.get(5) + "\",\"before\":1,\"after\":1}");
        assertThat(entry.filters()).isEqualTo(MetadataFilter.NONE);
        assertThat(entry.kbIds()).containsExactly(docs);
        assertThat(entry.chunks()).extracting(RetrievedChunk::rank).containsExactly(1, 2, 3);
        assertThat(entry.chunks()).allSatisfy(chunk -> assertThat(chunk.provenance()).isNull());
    }

    // Scenario: A wider window after the section
    @Test
    void aWiderWindowReadsFurther() throws Exception {
        JsonNode answer = call(KnowledgeTools.NEIGHBOURS,
                "{\"sectionId\": \"" + guideSections.get(5) + "\", \"after\": 2}", docs);

        assertThat(titles(answer)).containsExactly("Step 5", "Step 6", "Step 7", "Step 8");
    }

    // Scenario: The first section
    @Test
    void theFirstSectionHasNoneBefore() throws Exception {
        JsonNode answer = call(KnowledgeTools.NEIGHBOURS, "{\"sectionId\": \"" + guideSections.get(0) + "\"}", docs);

        assertThat(titles(answer)).containsExactly("Step 1", "Step 2");
    }

    // Scenario: Too wide a window
    @Test
    void aWindowOutsideZeroToTwoIsRefused() {
        assertFailure(KnowledgeTools.NEIGHBOURS, "{\"sectionId\": \"" + guideSections.get(5) + "\", \"before\": 3}",
                "before must be from 0 to 2.", docs);
        assertFailure(KnowledgeTools.NEIGHBOURS, "{\"sectionId\": \"" + guideSections.get(5) + "\", \"after\": -1}",
                "after must be from 0 to 2.", docs);
    }

    @Test
    void aSectionOutsideTheRunIsNotThere() {
        UUID secretSection = jdbcTemplate.queryForObject("SELECT id FROM chunk_bge_m3 WHERE doc_id = ?", UUID.class,
                secret);
        assertFailure(KnowledgeTools.NEIGHBOURS, "{\"sectionId\": \"" + secretSection + "\"}",
                "No section " + secretSection + " in this agent's knowledge bases.", docs);
        assertFailure(KnowledgeTools.NEIGHBOURS, "{\"sectionId\": \"not-an-id\"}",
                "sectionId must be a sectionId from a search or a read.", docs);
    }

    // Scenario: A short document
    @Test
    void aShortDocumentIsReadWhole() throws Exception {
        JsonNode answer = call(KnowledgeTools.DOCUMENT, "{\"documentId\": \"" + guide + "\"}", docs);

        assertThat(titles(answer)).hasSize(14).startsWith("Step 1").endsWith("Step 14");
        assertThat(answer.get("truncated").asBoolean()).isFalse();
        assertThat(answer.get("frontMatter").get("doc_type").asText()).isEqualTo("runbook");
        assertThat(answer.get("knowledgeBaseId").asText()).isEqualTo(docs.toString());
        KnowledgeToolLog.Entry entry = log.take();
        assertThat(entry.truncated()).isFalse();
        assertThat(entry.query()).isEqualTo("{\"documentId\":\"" + guide + "\"}");
    }

    // Scenario: A long document
    @Test
    void aLongDocumentIsCutAtThirty() throws Exception {
        JsonNode answer = call(KnowledgeTools.DOCUMENT, "{\"documentId\": \"" + manual + "\"}", docs);

        assertThat(titles(answer)).hasSize(30).startsWith("Part 1").endsWith("Part 30");
        assertThat(answer.get("truncated").asBoolean()).isTrue();
        assertThat(answer.get("frontMatter").isNull()).isTrue();
        KnowledgeToolLog.Entry entry = log.take();
        assertThat(entry.truncated()).isTrue();
        assertThat(entry.chunks()).hasSize(30);
    }

    // Scenario: The tools see only the run's knowledge bases
    @Test
    void aDocumentOutsideTheRunIsNotThere() {
        assertFailure(KnowledgeTools.DOCUMENT, "{\"documentId\": \"" + secret + "\"}",
                "No document " + secret + " in this agent's knowledge bases.", docs);
        assertThat(log.take()).isNull();
    }

    @Test
    void theReaderReturnsNoSectionsOfADocumentOutsideItsKnowledgeBases() {
        assertThat(reader.document(List.of(docs), secret, 30)).isEmpty();
        assertThat(reader.document(List.of(other), secret, 30)).extracting(RetrievedChunk::title)
                .containsExactly("Secret");
    }

    // Scenario: Documents of one type
    @Test
    void documentsAreListedByNameWithTheirMetadataAndNotLogged() throws Exception {
        JsonNode answer = call(KnowledgeTools.DOCUMENTS, "{\"docTypes\": [\"error_reference\"]}", docs, other);

        List<JsonNode> documents = list(answer.get("documents"));
        assertThat(documents).singleElement().satisfies(document -> {
            assertThat(document.get("document").asText()).isEqualTo("codes.md");
            assertThat(document.get("documentId").asText()).isEqualTo(codes.toString());
            assertThat(document.get("sections").asInt()).isEqualTo(1);
            assertThat(document.get("error_codes").get(0).asText()).isEqualTo("ERR_1");
        });
        assertThat(answer.get("truncated").asBoolean()).isFalse();
        assertThat(log.take().logged()).isFalse();

        JsonNode all = call(KnowledgeTools.DOCUMENTS, "{}", docs, other);
        assertThat(list(all.get("documents"))).extracting(document -> document.get("document").asText())
                .containsExactly("codes.md", "manual.md", "retry-guide.md", "secret.md");
    }

    // Scenarios: Other front matter is left out of a list; A document without front matter
    @Test
    void aListedDocumentHasOnlyTheMetadataThatFiltersAndOnlyWhereItHasAValue() throws Exception {
        UUID kb = insertKnowledgeBase("Listed");
        UUID all = document(kb, "all.md", """
                {"title": "All", "doc_type": "guide", "effective_from": "2026-01-01", "effective_to": "2026-06-01",
                 "api_versions": "all_supported", "error_codes": ["E1"], "owner_team": "docs"}""");
        document(kb, "none.md", null);
        document(kb, "some.md", "{\"title\": \"Some\", \"doc_type\": \" \", \"effective_to\": null, "
                + "\"api_versions\": [\"v1\"], \"error_codes\": []}");

        List<JsonNode> documents = list(call(KnowledgeTools.DOCUMENTS, "{}", kb).get("documents"));

        List<String> base = List.of("documentId", "knowledgeBaseId", "document", "sections");
        assertThat(documents).extracting(KnowledgeToolsTest::fields).containsExactly(
                with(base, "title", "doc_type", "effective_from", "effective_to", "api_versions", "error_codes"),
                base, with(base, "title", "api_versions"));
        assertThat(documents.get(0).get("api_versions").asText()).isEqualTo("all_supported");
        assertThat(fields(call(KnowledgeTools.DOCUMENT, "{\"documentId\": \"" + all + "\"}", kb).get("frontMatter")))
                .contains("title", "doc_type", "owner_team");
    }

    // Scenario: More than 50 documents
    @Test
    void moreThanFiftyDocumentsAreCut() throws Exception {
        UUID many = insertKnowledgeBase("Many");
        for (int i = 0; i < 60; i++) {
            insertDocument(many, "doc-%02d.md".formatted(i));
        }

        JsonNode answer = call(KnowledgeTools.DOCUMENTS, "{}", many);

        assertThat(list(answer.get("documents"))).hasSize(50).first()
                .satisfies(first -> assertThat(first.get("document").asText()).isEqualTo("doc-00.md"));
        assertThat(answer.get("truncated").asBoolean()).isTrue();
        assertThat(log.take().truncated()).isTrue();
    }

    @Test
    void noDocumentsIsASuccess() throws Exception {
        JsonNode answer = call(KnowledgeTools.DOCUMENTS, "{\"docTypes\": [\"none\"]}", docs);

        assertThat(answer.get("documents")).isEmpty();
        assertThat(answer.get("note").asText()).isEqualTo("No documents");
    }

    // Scenario: An unknown field
    @Test
    void anUnknownFieldIsRefusedNamingIt() {
        assertFailure(KnowledgeTools.DOCUMENT, "{\"documentId\": \"" + guide + "\", \"page\": 2}",
                "Unknown argument: page. Allowed: documentId.", docs);
    }

    @Test
    void eachSchemaAllowsNoOtherFieldsAndMarksTheRequiredOnes() throws Exception {
        Map<String, List<String>> required = Map.of(KnowledgeTools.SEARCH, List.of("query"),
                KnowledgeTools.NEIGHBOURS, List.of("sectionId"), KnowledgeTools.DOCUMENT, List.of("documentId"),
                KnowledgeTools.DOCUMENTS, List.of());
        assertThat(knowledgeTools.callbacks()).extracting(tool -> tool.getToolDefinition().name())
                .containsExactly(KnowledgeTools.SEARCH, KnowledgeTools.NEIGHBOURS, KnowledgeTools.DOCUMENT,
                        KnowledgeTools.DOCUMENTS);
        for (ToolCallback tool : knowledgeTools.callbacks()) {
            JsonNode schema = objectMapper.readTree(tool.getToolDefinition().inputSchema());
            assertThat(schema.get("additionalProperties").asBoolean()).isFalse();
            assertThat(list(schema.get("required"))).extracting(JsonNode::asText)
                    .containsExactlyElementsOf(required.get(tool.getToolDefinition().name()));
        }
    }

    @Test
    void aCallWithoutTheRunsContextFails() {
        ToolCallback search = tool(KnowledgeTools.SEARCH);
        assertThatThrownBy(() -> search.call("{\"query\": \"retry\"}")).isInstanceOf(ToolExecutionException.class);
        verify(embeddingModel, never()).embed(anyString());
    }

    /** Two sections of {@code a} with one of {@code b} between them, by distance. */
    private void interleaved(UUID kb, UUID a, UUID b) {
        section(kb, a, 1, "A1", "One.", 0.01f);
        section(kb, b, 1, "B1", "Two.", 0.02f);
        section(kb, a, 2, "A2", "Three.", 0.03f);
        recordTestIdentity(kb);
    }

    private JsonNode call(String name, String arguments, UUID... scope) throws Exception {
        ToolContext context = new ToolContext(Map.of(KnowledgeScope.CONTEXT_KEY, new KnowledgeScope(List.of(scope)),
                KnowledgeToolLog.CONTEXT_KEY, log, ReturnedSections.CONTEXT_KEY, returned));
        return objectMapper.readTree(tool(name).call(arguments, context));
    }

    private void assertFailure(String name, String arguments, String message, UUID... scope) {
        assertThatThrownBy(() -> call(name, arguments, scope))
                .isInstanceOf(ToolExecutionException.class)
                .extracting(Throwable::getCause)
                .isInstanceOfSatisfying(ToolCallFailure.class, failure -> {
                    assertThat(failure.kind()).isEqualTo(ToolFailureKind.INVALID_ARGUMENTS);
                    assertThat(failure.getMessage()).isEqualTo(message);
                });
    }

    private ToolCallback tool(String name) {
        return knowledgeTools.callbacks().stream().filter(tool -> tool.getToolDefinition().name().equals(name))
                .findFirst().orElseThrow();
    }

    private static List<JsonNode> list(JsonNode array) {
        List<JsonNode> items = new ArrayList<>();
        array.forEach(items::add);
        return items;
    }

    private static List<String> titles(JsonNode answer) {
        return list(answer.get("sections")).stream()
                .map(section -> list(section.get("headingPath")).getLast().asText()).toList();
    }

    private static List<String> ids(JsonNode answer) {
        return list(answer.get("sections")).stream().map(section -> section.get("sectionId").asText()).toList();
    }

    /** The names of a result's documents. */
    private static List<String> names(JsonNode answer) {
        return list(answer.get("documents")).stream().map(document -> document.get("document").asText()).toList();
    }

    private static List<String> fields(JsonNode object) {
        List<String> fields = new ArrayList<>();
        object.fieldNames().forEachRemaining(fields::add);
        return fields;
    }

    private static List<String> with(List<String> base, String... more) {
        List<String> all = new ArrayList<>(base);
        all.addAll(List.of(more));
        return all;
    }

    private UUID document(UUID kb, String name, String frontMatter) {
        UUID id = insertDocument(kb, name);
        if (frontMatter != null) {
            jdbcTemplate.update("UPDATE document SET source_metadata = ?::jsonb WHERE id = ?", frontMatter, id);
        }
        return id;
    }

    private UUID section(UUID kb, UUID doc, int number, String title, String content, float away) {
        ChunkEntity chunk = ChunkEntity.builder().kbId(kb).docId(doc).title(title).content(content)
                .sectionNo(number).headingPath(new String[]{title}).embedding(unitVector(away)).build();
        chunkMapper.insert(chunk);
        return chunk.getId();
    }

    private static List<RetrievedChunk> keepOrder(List<RetrievedChunk> candidates, int limit) {
        return candidates.stream().limit(limit).toList();
    }

}
