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

    private final KnowledgeToolLog log = new KnowledgeToolLog();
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
        assertThat(sections).extracting(section -> section.get("rank").asInt())
                .containsExactlyElementsOf(IntStream.rangeClosed(1, 10).boxed().toList());
        assertThat(sections).extracting(section -> section.get("document").asText()).contains("secret.md");
        KnowledgeToolLog.Entry entry = log.take();
        assertThat(entry.logged()).isTrue();
        assertThat(entry.strategy()).isEqualTo("hybrid");
        assertThat(entry.query()).isEqualTo("retry");
        assertThat(entry.kbIds()).containsExactly(docs, other);
        assertThat(entry.chunks()).hasSize(10).allSatisfy(chunk -> assertThat(chunk.provenance()).isNotNull());
    }

    // Scenario: A filtered search
    @Test
    void aFilteredSearchReturnsOnlyMatchingDocuments() throws Exception {
        JsonNode answer = call(KnowledgeTools.SEARCH, "{\"query\": \"retry\", \"docTypes\": [\"runbook\"]}", docs);

        assertThat(list(answer.get("sections"))).isNotEmpty()
                .allSatisfy(section -> assertThat(section.get("documentId").asText()).isEqualTo(guide.toString()));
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

        assertThat(list(answer.get("sections"))).extracting(section -> section.get("document").asText())
                .containsOnly("secret.md");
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

        List<String> fields = new ArrayList<>();
        hit.fieldNames().forEachRemaining(fields::add);
        assertThat(fields).containsExactly("sectionId", "documentId", "document", "title", "headingPath", "content",
                "rank");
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
        assertThat(answer.get("documentId").asText()).isEqualTo(guide.toString());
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
    void documentsAreListedByNameWithTheirFrontMatterAndNotLogged() throws Exception {
        JsonNode answer = call(KnowledgeTools.DOCUMENTS, "{\"docTypes\": [\"error_reference\"]}", docs, other);

        List<JsonNode> documents = list(answer.get("documents"));
        assertThat(documents).singleElement().satisfies(document -> {
            assertThat(document.get("document").asText()).isEqualTo("codes.md");
            assertThat(document.get("documentId").asText()).isEqualTo(codes.toString());
            assertThat(document.get("sections").asInt()).isEqualTo(1);
            assertThat(document.get("frontMatter").get("error_codes").get(0).asText()).isEqualTo("ERR_1");
        });
        assertThat(answer.get("truncated").asBoolean()).isFalse();
        assertThat(log.take().logged()).isFalse();

        JsonNode all = call(KnowledgeTools.DOCUMENTS, "{}", docs, other);
        assertThat(list(all.get("documents"))).extracting(document -> document.get("document").asText())
                .containsExactly("codes.md", "manual.md", "retry-guide.md", "secret.md");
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

    private JsonNode call(String name, String arguments, UUID... scope) throws Exception {
        ToolContext context = new ToolContext(Map.of(KnowledgeScope.CONTEXT_KEY, new KnowledgeScope(List.of(scope)),
                KnowledgeToolLog.CONTEXT_KEY, log));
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
        return list(answer.get("sections")).stream().map(section -> section.get("title").asText()).toList();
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
