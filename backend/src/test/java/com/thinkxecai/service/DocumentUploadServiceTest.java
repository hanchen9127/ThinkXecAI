package com.thinkxecai.service;

import com.thinkxecai.rag.retrieval.KeywordRetriever;
import com.thinkxecai.rag.retrieval.MetadataFilter;
import com.thinkxecai.rag.retrieval.RetrievedChunk;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.exception.BizException;
import com.thinkxecai.mapper.ChunkMapper;
import com.thinkxecai.model.entity.ChunkEntity;
import com.thinkxecai.model.vo.DocumentVO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.FileSystemUtils;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Upload end to end against the real database and a temporary storage directory; only the embedding model is mocked. */
class DocumentUploadServiceTest extends ServiceTestSupport {

    private static final Path STORAGE = createStorageDirectory();
    private static final String MARKDOWN = "intro\n\n# Install\nRun `mvn test`.\n\n## Usage\n| a | b |\n|---|---|\n| 1 | 2 |\n";
    private static final List<String> TITLES = List.of("Install", "Usage");
    private static final String FRONT_MATTER_MARKDOWN =
            "---\ndoc_id: GUIDE-1\ndoc_type: guide\neffective_to: null\n---\n\n# Intro\nA line.\n";
    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    private DocumentFacadeService documentFacadeService;

    @Autowired
    private ChunkMapper chunkMapper;

    /** The application's own mapper, which writes the API's responses. */
    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private KeywordRetriever keywordRetriever;

    @MockitoBean
    private EmbeddingModel embeddingModel;

    @MockitoSpyBean
    private DocumentStorageService storage;

    @DynamicPropertySource
    static void useTemporaryStorage(DynamicPropertyRegistry registry) {
        registry.add("thinkxecai.document.storage-path", STORAGE::toString);
    }

    @Test
    void storesTheDocumentItsFileAndOneChunkPerSection() throws IOException {
        UUID kb = insertKnowledgeBase("kb");
        when(embeddingModel.embed(TITLES)).thenReturn(List.of(vector(0), vector(1)));

        DocumentVO document = documentFacadeService.uploadDocument(kb, "guide.md", bytes(MARKDOWN));

        assertThat(document.getName()).isEqualTo("guide.md");
        assertThat(document.getKbId()).isEqualTo(kb.toString());
        String filePath = (String) document.getMetadata().get("filePath");
        assertThat(filePath).matches(kb + "/" + document.getId() + "/[0-9a-f-]{36}\\.md");
        assertThat(Files.readString(STORAGE.resolve(filePath))).isEqualTo(MARKDOWN);

        List<ChunkEntity> chunks = jdbcTemplate.query("SELECT id, kb_id, title, content FROM chunk_bge_m3 WHERE doc_id = ?",
                new BeanPropertyRowMapper<>(ChunkEntity.class), UUID.fromString(document.getId()));
        assertThat(chunks).extracting(ChunkEntity::getTitle).containsExactlyInAnyOrderElementsOf(TITLES);
        assertThat(chunks).filteredOn(chunk -> chunk.getTitle().equals("Usage"))
                .extracting(ChunkEntity::getContent).containsExactly("| a | b |\n|---|---|\n| 1 | 2 |");
        assertThat(chunks).allSatisfy(chunk -> assertThat(chunk.getKbId()).isEqualTo(kb));
        assertThat(chunkMapper.selectById(chunks.get(0).getId()).getEmbedding()).hasSize(1024);
        verify(embeddingModel).embed(TITLES);
    }

    // Each chunk records its place in its document (ADR 075)
    @Test
    void everyChunkRecordsItsSectionNumberAndHeadingPath() {
        UUID kb = insertKnowledgeBase("kb");
        when(embeddingModel.embed(TITLES)).thenReturn(List.of(vector(0), vector(1)));

        DocumentVO document = documentFacadeService.uploadDocument(kb, "guide.md", bytes(MARKDOWN));

        List<ChunkEntity> chunks = jdbcTemplate.query(
                "SELECT id FROM chunk_bge_m3 WHERE doc_id = ? ORDER BY section_no",
                new BeanPropertyRowMapper<>(ChunkEntity.class), UUID.fromString(document.getId()));
        assertThat(chunks).map(chunk -> chunkMapper.selectById(chunk.getId()))
                .extracting(ChunkEntity::getTitle, ChunkEntity::getSectionNo, ChunkEntity::getHeadingPath)
                .containsExactly(
                        tuple("Install", 1, new String[]{"Install"}),
                        tuple("Usage", 2, new String[]{"Install", "Usage"}));
    }

    @Test
    void keepsOnlyTheFileNameAndStoresTheExtensionFromTheAllowlistInLowerCase() {
        UUID kb = insertKnowledgeBase("kb");
        when(embeddingModel.embed(List.of("Install"))).thenReturn(List.of(vector(0)));

        DocumentVO document = documentFacadeService.uploadDocument(kb, "C:\\docs\\../Guide.MARKDOWN", bytes("# Install\nx"));

        assertThat(document.getName()).isEqualTo("Guide.MARKDOWN");
        assertThat((String) document.getMetadata().get("filePath")).endsWith(".markdown");
    }

    @Test
    void refusesAnUnknownKnowledgeBase() {
        assertRefusedBeforeAnyWork(UUID.randomUUID(), "guide.md", bytes(MARKDOWN), "kbId: unknown knowledge base");
    }

    @Test
    void refusesFilesThatAreNotMarkdown() {
        UUID kb = insertKnowledgeBase("kb");
        for (String name : new String[]{"notes.txt", "README", ".md", "guide.md.exe", "", null}) {
            assertRefusedBeforeAnyWork(kb, name, bytes(MARKDOWN), "file: only Markdown files");
        }
    }

    @Test
    void acceptsAFileNameOf200CharactersNotCountingTheClientPath() {
        UUID kb = insertKnowledgeBase("kb");
        when(embeddingModel.embed(List.of("Install"))).thenReturn(List.of(vector(0)));
        String longest = "a".repeat(197) + ".md";

        DocumentVO document = documentFacadeService.uploadDocument(kb, "C:\\docs\\" + longest, bytes("# Install\nx"));

        assertThat(document.getName()).isEqualTo(longest);
    }

    @Test
    void refusesAFileNameLongerThan200Characters() {
        assertRefusedBeforeAnyWork(insertKnowledgeBase("kb"), "a".repeat(198) + ".md", bytes(MARKDOWN),
                "file: name is longer than 200 characters");
    }

    @Test
    void acceptsAtMost500SectionsAndEmbedsThemInOneCall() {
        UUID kb = insertKnowledgeBase("kb");
        // Distinct vectors away from NaiveRetrievalTest's query point: rolled-back rows stay in the HNSW index until
        // VACUUM, and 500 copies of one vector there crowded that test's small knowledge base out of the scan.
        when(embeddingModel.embed(anyList())).thenAnswer(call -> IntStream.range(0, ((List<?>) call.getArgument(0)).size())
                .mapToObj(i -> vector(100 + i)).toList());

        DocumentVO document = documentFacadeService.uploadDocument(kb, "guide.md", bytes("# s\nx\n".repeat(500)));

        assertThat(countRows("chunk_bge_m3", "doc_id = ?", UUID.fromString(document.getId()))).isEqualTo(500);
        verify(embeddingModel).embed(anyList());
    }

    @Test
    void refusesMoreThan500Sections() {
        assertRefusedBeforeAnyWork(insertKnowledgeBase("kb"), "guide.md", bytes("# s\n".repeat(501)),
                "file: has more than 500 sections");
    }

    @Test
    void refusesNulCharacters() {
        // valid UTF-8, but PostgreSQL cannot store it; refused before the embedding call instead of failing after it
        assertRefusedBeforeAnyWork(insertKnowledgeBase("kb"), "guide.md", bytes("# A\na\u0000b"),
                "file: must not contain NUL characters");
    }

    @Test
    void refusesANulCharacterInTheFileName() {
        // a percent-encoded filename*= parameter can carry one; the document name is stored as text
        assertRefusedBeforeAnyWork(insertKnowledgeBase("kb"), "gui\u0000de.md", bytes(MARKDOWN),
                "file: name must not contain NUL characters");
    }

    @Test
    void refusesADocumentNestedTooDeeplyToParse() {
        // 20,000 nested list markers overflow the parser's stack (10,000 already do)
        assertRefusedBeforeAnyWork(insertKnowledgeBase("kb"), "guide.md", bytes("# A\n" + "- ".repeat(20_000) + "x"),
                "file: is nested too deeply to read");
    }

    @Test
    void refusesAnEmptyFile() {
        assertRefusedBeforeAnyWork(insertKnowledgeBase("kb"), "guide.md", new byte[0], "file: is empty");
    }

    @Test
    void refusesTextThatIsNotUtf8() {
        byte[] gbk = "# 安装\n内容".getBytes(Charset.forName("GBK"));

        assertRefusedBeforeAnyWork(insertKnowledgeBase("kb"), "guide.md", gbk, "file: must be UTF-8");
    }

    @Test
    void refusesMarkdownWithoutAHeadingWithText() {
        assertRefusedBeforeAnyWork(insertKnowledgeBase("kb"), "guide.md", bytes("text only\n\n#\n"), "file: has no heading with text");
    }

    @Test
    void anEmbeddingFailureLeavesNothingBehind() {
        UUID kb = insertKnowledgeBase("kb");
        when(embeddingModel.embed(TITLES)).thenThrow(new IllegalStateException("Ollama is down"));

        assertThatThrownBy(() -> documentFacadeService.uploadDocument(kb, "guide.md", bytes(MARKDOWN)))
                .hasMessage("Ollama is down");

        assertNothingStored(kb);
    }

    /** Runs without the test transaction: only a real rollback triggers the file cleanup. */
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void aFailureAfterTheFileIsSavedRollsBackTheRowsAndDeletesTheFile() {
        UUID kb = insertKnowledgeBase("kb");
        try {
            // A vector holding NaN has the right size but is rejected by pgvector, so the chunk insert
            // fails after the document row and the file have been written.
            float[] notANumber = new float[1024];
            notANumber[0] = Float.NaN;
            when(embeddingModel.embed(TITLES)).thenReturn(List.of(notANumber, notANumber));

            assertThatThrownBy(() -> documentFacadeService.uploadDocument(kb, "guide.md", bytes(MARKDOWN)))
                    .hasMessageContaining("NaN");

            assertNothingStored(kb);
        } finally {
            deleteCommittedKnowledgeBase(kb);
        }
    }

    /** The cleanup is registered before the file is written, so even a write that fails halfway is removed. */
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void aSaveThatFailsAfterWritingLeavesNoFile() {
        UUID kb = insertKnowledgeBase("kb");
        try {
            when(embeddingModel.embed(TITLES)).thenReturn(List.of(vector(0), vector(1)));
            doAnswer(invocation -> {
                invocation.callRealMethod();
                throw new UncheckedIOException(new IOException("disk full"));
            }).when(storage).save(any(), any(), any(), any());

            assertThatThrownBy(() -> documentFacadeService.uploadDocument(kb, "guide.md", bytes(MARKDOWN)))
                    .hasMessageContaining("disk full");

            assertNothingStored(kb);
        } finally {
            deleteCommittedKnowledgeBase(kb);
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void aCommittedUploadEmbedsBeforeItsTransactionAndKeepsItsFile() {
        UUID kb = insertKnowledgeBase("kb");
        try {
            AtomicBoolean transactionDuringEmbedding = new AtomicBoolean(true);
            when(embeddingModel.embed(TITLES)).thenAnswer(invocation -> {
                transactionDuringEmbedding.set(TransactionSynchronizationManager.isActualTransactionActive());
                return List.of(vector(0), vector(1));
            });

            DocumentVO document = documentFacadeService.uploadDocument(kb, "guide.md", bytes(MARKDOWN));

            assertThat(transactionDuringEmbedding).isFalse();
            assertThat(STORAGE.resolve((String) document.getMetadata().get("filePath"))).exists();
            assertThat(countRows("chunk_bge_m3", "kb_id = ?", kb)).isEqualTo(2);
        } finally {
            deleteCommittedKnowledgeBase(kb);
        }
    }

    // Scenario: Front matter is kept and appears in no chunk (ADR 075)
    @Test
    void storesTheFrontMatterAsSourceMetadataAndEmbedsOnlyTheSectionsAfterIt() throws Exception {
        UUID kb = insertKnowledgeBase("kb");
        when(embeddingModel.embed(List.of("Intro"))).thenReturn(List.of(vector(0)));

        DocumentVO document = documentFacadeService.uploadDocument(kb, "guide.md", bytes(FRONT_MATTER_MARKDOWN));

        UUID documentId = UUID.fromString(document.getId());
        String stored = sourceMetadata(documentId);
        assertThat(stored).isNotNull();
        assertThat(JSON.readTree(stored))
                .isEqualTo(JSON.readTree("{\"doc_id\": \"GUIDE-1\", \"doc_type\": \"guide\", \"effective_to\": null}"));
        List<ChunkEntity> chunks = jdbcTemplate.query("SELECT title, content FROM chunk_bge_m3 WHERE doc_id = ?",
                new BeanPropertyRowMapper<>(ChunkEntity.class), documentId);
        assertThat(chunks).singleElement().satisfies(chunk -> {
            assertThat(chunk.getTitle()).isEqualTo("Intro");
            assertThat(chunk.getContent()).isEqualTo("A line.").doesNotContain("doc_id");
        });
        verify(embeddingModel).embed(List.of("Intro"));
    }

    // Scenarios: A document without front matter is ingested as before; An empty block is accepted without metadata
    @ParameterizedTest
    @ValueSource(strings = {"# Intro\nA line.\n", "---\n---\n# Intro\nA line.\n"})
    void aDocumentWithoutFrontMatterOrWithAnEmptyBlockHasNoSourceMetadata(String markdown) {
        UUID kb = insertKnowledgeBase("kb");
        when(embeddingModel.embed(List.of("Intro"))).thenReturn(List.of(vector(0)));

        DocumentVO document = documentFacadeService.uploadDocument(kb, "guide.md", bytes(markdown));

        assertThat(sourceMetadata(UUID.fromString(document.getId()))).isNull();
        assertThat(countRows("chunk_bge_m3", "kb_id = ?", kb)).isEqualTo(1);
    }

    // Scenario: Document responses do not show the front matter
    @Test
    void documentResponsesDoNotShowTheFrontMatter() throws Exception {
        UUID kb = insertKnowledgeBase("kb");
        when(embeddingModel.embed(List.of("Intro"))).thenReturn(List.of(vector(0)));

        DocumentVO uploaded = documentFacadeService.uploadDocument(kb, "guide.md", bytes(FRONT_MATTER_MARKDOWN));
        List<DocumentVO> listed = documentFacadeService.listDocumentsByKb(kb);

        assertThat(uploaded.getMetadata()).containsOnlyKeys("filePath");
        assertThat(listed).singleElement().satisfies(document ->
                assertThat(document.getMetadata()).containsOnlyKeys("filePath"));
        assertThat(objectMapper.writeValueAsString(uploaded) + objectMapper.writeValueAsString(listed))
                .doesNotContain("doc_id", "GUIDE-1", "doc_type");
    }

    // Requirement: Malformed front matter is refused (each scenario, and nothing stored or embedded)
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "---\\ndoc_type: [guide\\n---\\n# Intro\\n  | file: front matter is not valid YAML (line 2)",
            "---\\nMeeting notes\\n---\\n# Intro\\n     | file: front matter must be key: value pairs",
            "---\\n# Intro\\ntext\\n                    | file: front matter is not closed",
            "---\\neffective_from: soon\\n---\\n# A\\n  | file: front matter: effective_from must be a date",
            "---\\nerror_codes: E-1001\\n---\\n# A\\n   | file: front matter: error_codes must be a list of text",
            "---\\napi_versions: latest\\n---\\n# A\\n  | file: front matter: api_versions must be a list of text or all_supported",
            // Each of these reached the database and failed there with a 500 (PR #28 review).
            "---\\nnote: \"a\\0b\"\\n---\\n# A\\n      | file: front matter must not contain NUL characters",
            "---\\ndoc_id: \"A\\0\"\\n---\\n# A\\n     | file: front matter must not contain NUL characters",
            "---\\nouter: {~: 1}\\n---\\n# A\\n       | file: front matter keys must be text",
            "---\\neffective_from: 0000-01-01\\n---\\n# A\\n | file: front matter: effective_from must be a date",
            "---\\nn: !!int abc\\n---\\n# A\\n        | file: front matter is not valid YAML: a tagged value does not fit its tag"})
    void malformedFrontMatterIsRefusedBeforeAnyWork(String markdown, String message) {
        assertRefusedBeforeAnyWork(insertKnowledgeBase("kb"), "guide.md", bytes(markdown.replace("\\n", "\n")), message);
    }

    // Each reached the database and failed there with a 500 (PR #28 review, round 2): jsonb's numeric overflows, and
    // the unique index on doc_id refuses an entry over 2,704 bytes.
    @Test
    void frontMatterTooLargeToStoreIsRefusedBeforeAnyWork() {
        assertRefusedBeforeAnyWork(insertKnowledgeBase("kb"), "guide.md",
                bytes("---\nn: !!int " + "9".repeat(131_073) + "\n---\n# A\n"),
                "file: front matter numbers must have at most 1000 digits");
        assertRefusedBeforeAnyWork(insertKnowledgeBase("kb2"), "guide.md",
                bytes("---\ndoc_id: " + "x".repeat(3000) + "\n---\n# A\n"),
                "file: front matter: doc_id must be at most 200 characters");
    }

    // Scenario: A second upload with the same document id is refused
    @Test
    void aSecondUploadWithTheSameDocumentIdIsRefusedBeforeEmbedding() {
        UUID kb = insertKnowledgeBase("kb");
        when(embeddingModel.embed(List.of("Intro"))).thenReturn(List.of(vector(0)));
        documentFacadeService.uploadDocument(kb, "guide.md", bytes(FRONT_MATTER_MARKDOWN));

        assertThatThrownBy(() -> documentFacadeService.uploadDocument(kb, "guide-v2.md",
                bytes("---\ndoc_id: GUIDE-1\n---\n# Other\nx\n")))
                .isInstanceOf(BizException.class)
                .hasMessage("file: a document with doc_id GUIDE-1 already exists in this knowledge base")
                .extracting("code").isEqualTo(409);
        verify(embeddingModel, times(1)).embed(anyList());
        assertThat(countRows("document", "kb_id = ?", kb)).isEqualTo(1);
        assertThat(countRows("chunk_bge_m3", "kb_id = ?", kb)).isEqualTo(1);
        assertThat(filesUnder(STORAGE.resolve(kb.toString()))).hasSize(1);
    }

    // Scenario: Another knowledge base may use the same document id
    @Test
    void anotherKnowledgeBaseMayUseTheSameDocumentId() {
        UUID first = insertKnowledgeBase("first");
        UUID second = insertKnowledgeBase("second");
        when(embeddingModel.embed(List.of("Intro"))).thenReturn(List.of(vector(0)));
        documentFacadeService.uploadDocument(first, "guide.md", bytes(FRONT_MATTER_MARKDOWN));

        documentFacadeService.uploadDocument(second, "guide.md", bytes(FRONT_MATTER_MARKDOWN));

        assertThat(countRows("document", "kb_id = ?", second)).isEqualTo(1);
    }

    // Scenario: Racing uploads with the same document id
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void ofTwoRacingUploadsWithTheSameDocumentIdTheSecondIsRefusedAndLeavesNothing() {
        UUID kb = insertKnowledgeBase("kb");
        try {
            // The rival commits while this upload is in its embedding call, after its doc_id check passed.
            when(embeddingModel.embed(List.of("Intro"))).thenAnswer(invocation -> {
                jdbcTemplate.update("INSERT INTO document (kb_id, name, source_metadata) "
                        + "VALUES (?, 'rival.md', '{\"doc_id\": \"GUIDE-1\"}')", kb);
                return List.of(vector(0));
            });

            assertThatThrownBy(() -> documentFacadeService.uploadDocument(kb, "guide.md", bytes(FRONT_MATTER_MARKDOWN)))
                    .isInstanceOf(BizException.class)
                    .hasMessage("file: a document with doc_id GUIDE-1 already exists in this knowledge base")
                    .extracting("code").isEqualTo(409);
            assertThat(jdbcTemplate.queryForList("SELECT name FROM document WHERE kb_id = ?", String.class, kb))
                    .containsExactly("rival.md");
            assertThat(countRows("chunk_bge_m3", "kb_id = ?", kb)).isZero();
            assertThat(filesUnder(STORAGE.resolve(kb.toString()))).isEmpty();
        } finally {
            deleteCommittedKnowledgeBase(kb);
        }
    }

    private String sourceMetadata(UUID documentId) {
        return jdbcTemplate.queryForObject("SELECT source_metadata::text FROM document WHERE id = ?", String.class, documentId);
    }

    private void assertRefusedBeforeAnyWork(UUID kbId, String fileName, byte[] content, String message) {
        assertThatThrownBy(() -> documentFacadeService.uploadDocument(kbId, fileName, content))
                .isInstanceOf(BizException.class)
                .hasMessageStartingWith(message)
                .extracting("code").isEqualTo(400);
        verify(embeddingModel, never()).embed(anyList());
        assertNothingStored(kbId);
    }

    private void assertNothingStored(UUID kbId) {
        assertThat(countRows("document", "kb_id = ?", kbId)).isZero();
        assertThat(countRows("chunk_bge_m3", "kb_id = ?", kbId)).isZero();
        assertThat(filesUnder(STORAGE.resolve(kbId.toString()))).isEmpty();
    }

    /** Rows committed by a test without the test transaction; chunks and documents go by cascade. */
    private void deleteCommittedKnowledgeBase(UUID kbId) {
        jdbcTemplate.update("DELETE FROM knowledge_base WHERE id = ?", kbId);
        try {
            FileSystemUtils.deleteRecursively(STORAGE.resolve(kbId.toString()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static List<Path> filesUnder(Path directory) {
        if (!Files.exists(directory)) {
            return List.of();
        }
        try (Stream<Path> paths = Files.walk(directory)) {
            return paths.filter(Files::isRegularFile).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // Scenario: An uploaded document is searchable at once; Scenario: A deleted document is not found (keyword index)
    @Test
    void anUploadedDocumentIsFoundByKeywordsAtOnceAndNotOnceDeleted() {
        UUID kb = insertKnowledgeBase("kb");
        float[] awayFromEveryQuery = new float[1024];
        java.util.Arrays.fill(awayFromEveryQuery, -1f / 32);
        when(embeddingModel.embed(List.of("退款说明"))).thenReturn(List.of(awayFromEveryQuery));

        DocumentVO document = documentFacadeService.uploadDocument(kb, "refunds.md",
                bytes("# 退款说明\n退款失败时请检查订单状态\n"));

        assertThat(keywordRetriever.candidates("订单", List.of(kb), MetadataFilter.NONE, 3))
                .extracting(RetrievedChunk::title).containsExactly("退款说明");

        documentFacadeService.deleteDocument(UUID.fromString(document.getId()));

        assertThat(keywordRetriever.candidates("订单", List.of(kb), MetadataFilter.NONE, 3)).isEmpty();
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static float[] vector(int dimension) {
        float[] v = new float[1024];
        v[dimension] = 1f;
        return v;
    }

    private static Path createStorageDirectory() {
        try {
            return Files.createTempDirectory("thinkxecai-upload-test");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

}
