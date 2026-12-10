package com.thinkxecai.service;

import com.thinkxecai.exception.BizException;
import com.thinkxecai.rag.embedding.EmbeddingIdentity;
import com.thinkxecai.rag.embedding.EmbeddingIdentitySource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.FileSystemUtils;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static com.thinkxecai.common.LogAssertions.assertWarned;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * An upload never mixes embedding identities in one knowledge base (document-ingestion, ADR 078), against the real
 * database; the embedding model and the identity source are mocked.
 */
@ExtendWith(OutputCaptureExtension.class)
class UploadEmbeddingIdentityTest extends ServiceTestSupport {

    private static final Path STORAGE = createStorageDirectory();
    private static final String MARKDOWN = "# Install\nRun it.\n\n# Usage\nUse it.\n";
    private static final List<String> TITLES = List.of("Install", "Usage");
    private static final EmbeddingIdentity CURRENT =
            new EmbeddingIdentity("ollama", "bge-m3", "sha256:new", 1024, "title");
    private static final EmbeddingIdentity EARLIER =
            new EmbeddingIdentity("ollama", "bge-m3", "sha256:old", 1024, "title");
    private static final String REFUSAL = "kbId: this knowledge base holds sections embedded with a different "
            + "embedding model or input; re-embed the knowledge base, delete its documents and upload them again, or "
            + "use a new knowledge base";

    @Autowired
    private DocumentFacadeService documentFacadeService;

    @MockitoBean
    private EmbeddingModel embeddingModel;

    @MockitoBean
    private EmbeddingIdentitySource identitySource;

    @MockitoSpyBean
    private DocumentStorageService storage;

    @DynamicPropertySource
    static void useTemporaryStorage(DynamicPropertyRegistry registry) {
        registry.add("thinkxecai.document.storage-path", STORAGE::toString);
    }

    @BeforeEach
    void currentIdentityAndVectors() {
        when(identitySource.current()).thenReturn(CURRENT);
        when(embeddingModel.embed(TITLES)).thenReturn(List.of(vector(0), vector(1)));
    }

    // Scenarios: The first upload records the identity; An earlier empty knowledge base works at once
    @Test
    void theFirstUploadRecordsTheIdentity() {
        UUID kb = insertKnowledgeBase("kb");

        documentFacadeService.uploadDocument(kb, "guide.md", bytes(MARKDOWN));

        assertThat(recorded(kb)).isEqualTo(CURRENT);
        assertThat(countRows("chunk_bge_m3", "kb_id = ?", kb)).isEqualTo(2);
    }

    /** Scenario "The first upload records the identity", with another input: its text is embedded and recorded. */
    @Test
    void anUploadEmbedsTheConfiguredInputAndRecordsIt() {
        EmbeddingIdentity titleContent = withInput("title-content");
        when(identitySource.current()).thenReturn(titleContent);
        when(embeddingModel.embed(List.of("Install\n\nRun it.", "Usage\n\nUse it.")))
                .thenReturn(List.of(vector(0), vector(1)));
        UUID kb = insertKnowledgeBase("kb");

        documentFacadeService.uploadDocument(kb, "guide.md", bytes(MARKDOWN));

        assertThat(recorded(kb)).isEqualTo(titleContent);
        assertThat(countRows("chunk_bge_m3", "kb_id = ?", kb)).isEqualTo(2);
    }

    @Test
    void anUploadWithPathContentEmbedsEachSectionsHeadingPath() {
        when(identitySource.current()).thenReturn(withInput("path-content"));
        when(embeddingModel.embed(List.of("Guide\n\nRead me.", "Guide > Linux\n\nUse the package.")))
                .thenReturn(List.of(vector(0), vector(1)));
        UUID kb = insertKnowledgeBase("kb");

        documentFacadeService.uploadDocument(kb, "guide.md", bytes("# Guide\nRead me.\n\n## Linux\nUse the package.\n"));

        assertThat(countRows("chunk_bge_m3", "kb_id = ?", kb)).isEqualTo(2);
    }

    // Scenario: An upload after the input changed is refused
    @Test
    void anUploadAfterTheInputChangedIsRefusedWithoutEmbedding() {
        UUID kb = insertKnowledgeBase("kb");
        insertChunk(kb);
        recordIdentity(kb, CURRENT);
        when(identitySource.current()).thenReturn(withInput("path-content"));

        assertRefused(kb);

        verify(embeddingModel, never()).embed(anyList());
        assertThat(recorded(kb)).isEqualTo(CURRENT);
    }

    @Test
    void anUploadWithTheSameIdentityIsStoredAndKeepsIt() {
        UUID kb = insertKnowledgeBase("kb");
        documentFacadeService.uploadDocument(kb, "first.md", bytes(MARKDOWN));

        documentFacadeService.uploadDocument(kb, "second.md", bytes(MARKDOWN));

        assertThat(countRows("document", "kb_id = ?", kb)).isEqualTo(2);
        assertThat(recorded(kb)).isEqualTo(CURRENT);
    }

    // Scenario: An emptied knowledge base takes the current identity
    @Test
    void anEmptiedKnowledgeBaseTakesTheCurrentIdentity() {
        UUID kb = insertKnowledgeBase("kb");
        recordIdentity(kb, EARLIER);

        documentFacadeService.uploadDocument(kb, "guide.md", bytes(MARKDOWN));

        assertThat(recorded(kb)).isEqualTo(CURRENT);
        assertThat(countRows("chunk_bge_m3", "kb_id = ?", kb)).isEqualTo(2);
    }

    // Scenario: An upload after the model was pulled again is refused
    @Test
    void anUploadAfterTheModelWasPulledAgainIsRefusedWithoutEmbedding() {
        UUID kb = insertKnowledgeBase("kb");
        insertChunk(kb);
        recordIdentity(kb, EARLIER);

        assertRefused(kb);

        verify(embeddingModel, never()).embed(anyList());
        assertThat(recorded(kb)).isEqualTo(EARLIER);
    }

    // Scenario: An upload into a knowledge base with no identity is refused
    @Test
    void anUploadIntoAKnowledgeBaseWithChunksButNoIdentityIsRefused() {
        UUID kb = insertKnowledgeBase("kb");
        insertChunk(kb);

        assertRefused(kb);

        verify(embeddingModel, never()).embed(anyList());
        assertThat(recorded(kb)).isNull();
    }

    // Scenario: The user gets the fix, the log gets the values
    @Test
    void theMessageGivesTheFixAndTheLogGivesTheValues(CapturedOutput output) {
        UUID kb = insertKnowledgeBase("Policies");
        insertChunk(kb);
        recordIdentity(kb, EARLIER);

        assertThatThrownBy(() -> documentFacadeService.uploadDocument(kb, "guide.md", bytes(MARKDOWN)))
                .hasMessage(REFUSAL)
                .hasMessageNotContaining("sha256");

        assertWarned(output, "Upload refused: knowledge base Policies (" + kb + ")",
                "digest recorded sha256:old, current sha256:new");
    }

    /** The check under the lock: a rival committed chunks of another identity during this upload's embedding call. */
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void chunksOfAnotherIdentityCommittedDuringTheEmbeddingCallRefuseTheUpload() {
        UUID kb = insertKnowledgeBase("kb");
        try {
            when(embeddingModel.embed(TITLES)).thenAnswer(invocation -> {
                insertChunk(kb);
                recordIdentity(kb, EARLIER);
                return List.of(vector(0), vector(1));
            });

            assertThatThrownBy(() -> documentFacadeService.uploadDocument(kb, "guide.md", bytes(MARKDOWN)))
                    .isInstanceOf(BizException.class)
                    .hasMessage(REFUSAL);

            assertThat(jdbcTemplate.queryForList("SELECT name FROM document WHERE kb_id = ?", String.class, kb))
                    .containsExactly("rival.md");
            assertThat(recorded(kb)).isEqualTo(EARLIER);
            assertThat(filesUnder(STORAGE.resolve(kb.toString()))).isEmpty();
        } finally {
            deleteCommittedKnowledgeBase(kb);
        }
    }

    /**
     * Scenario: Racing uploads into an empty knowledge base keep one identity. Both uploads pass the first check and
     * embed, each with its own digest; then each waits inside its save for the other. Under the knowledge base's
     * write lock the second cannot reach its save until the first has committed, so the first waits out the barrier
     * alone, and the second then finds chunks of another identity.
     */
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void ofTwoRacingUploadsIntoAnEmptyKnowledgeBaseOnlyOneIsStored() throws Exception {
        UUID kb = insertKnowledgeBase("kb");
        try {
            CyclicBarrier bothEmbedded = new CyclicBarrier(2);
            CyclicBarrier bothSaving = new CyclicBarrier(2);
            when(identitySource.current()).thenAnswer(invocation ->
                    Thread.currentThread().getName().endsWith("-a") ? CURRENT : EARLIER);
            when(embeddingModel.embed(TITLES)).thenAnswer(invocation -> {
                bothEmbedded.await(10, TimeUnit.SECONDS);
                return List.of(vector(0), vector(1));
            });
            doAnswer(invocation -> {
                try {
                    bothSaving.await(2, TimeUnit.SECONDS);
                } catch (TimeoutException | BrokenBarrierException alone) {
                    // Expected with the lock: the other upload waits for this one's commit.
                }
                return invocation.callRealMethod();
            }).when(storage).save(any(), any(), any(), any());

            CompletableFuture<Object> a = upload(kb, "a.md", "upload-a");
            CompletableFuture<Object> b = upload(kb, "b.md", "upload-b");
            List<Object> outcomes = new ArrayList<>(List.of(a.get(30, TimeUnit.SECONDS), b.get(30, TimeUnit.SECONDS)));

            assertThat(outcomes).filteredOn(BizException.class::isInstance).singleElement()
                    .extracting("message").isEqualTo(REFUSAL);
            assertThat(countRows("document", "kb_id = ?", kb)).isEqualTo(1);
            String storedName = jdbcTemplate.queryForObject("SELECT name FROM document WHERE kb_id = ?", String.class, kb);
            assertThat(recorded(kb)).isEqualTo(storedName.equals("a.md") ? CURRENT : EARLIER);
            assertThat(filesUnder(STORAGE.resolve(kb.toString()))).hasSize(1);
        } finally {
            deleteCommittedKnowledgeBase(kb);
        }
    }

    private CompletableFuture<Object> upload(UUID kb, String fileName, String threadName) {
        CompletableFuture<Object> outcome = new CompletableFuture<>();
        Thread thread = new Thread(() -> {
            try {
                outcome.complete(documentFacadeService.uploadDocument(kb, fileName, bytes(MARKDOWN)));
            } catch (RuntimeException e) {
                outcome.complete(e);
            }
        }, threadName);
        thread.start();
        return outcome;
    }

    private static EmbeddingIdentity withInput(String input) {
        return new EmbeddingIdentity(CURRENT.provider(), CURRENT.model(), CURRENT.digest(), CURRENT.dimensions(), input);
    }

    private void assertRefused(UUID kb) {
        long chunksBefore = countRows("chunk_bge_m3", "kb_id = ?", kb);
        assertThatThrownBy(() -> documentFacadeService.uploadDocument(kb, "guide.md", bytes(MARKDOWN)))
                .isInstanceOf(BizException.class)
                .hasMessage(REFUSAL)
                .extracting("code").isEqualTo(409);
        assertThat(jdbcTemplate.queryForList("SELECT name FROM document WHERE kb_id = ?", String.class, kb))
                .containsExactly("rival.md");
        assertThat(countRows("chunk_bge_m3", "kb_id = ?", kb)).isEqualTo(chunksBefore);
        assertThat(filesUnder(STORAGE.resolve(kb.toString()))).isEmpty();
    }

    /** A document and one chunk written directly, as an earlier upload left them. */
    private void insertChunk(UUID kb) {
        UUID document = jdbcTemplate.queryForObject(
                "INSERT INTO document (kb_id, name) VALUES (?, 'rival.md') RETURNING id", UUID.class, kb);
        jdbcTemplate.update("INSERT INTO chunk_bge_m3 (kb_id, doc_id, title, content, embedding) "
                + "VALUES (?, ?, 'Intro', '', ?::vector)", kb, document, Arrays.toString(vector(2)));
    }

    private EmbeddingIdentity recorded(UUID kb) {
        Map<String, Object> row = jdbcTemplate.queryForMap("""
                SELECT embedding_provider, embedding_model, embedding_digest, embedding_dimensions, embedding_input
                FROM knowledge_base WHERE id = ?""", kb);
        return row.get("embedding_provider") == null ? null : new EmbeddingIdentity(
                (String) row.get("embedding_provider"), (String) row.get("embedding_model"),
                (String) row.get("embedding_digest"), (Integer) row.get("embedding_dimensions"),
                (String) row.get("embedding_input"));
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
        try (var paths = Files.walk(directory)) {
            return paths.filter(Files::isRegularFile).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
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
            return Files.createTempDirectory("thinkxecai-identity-test");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

}
