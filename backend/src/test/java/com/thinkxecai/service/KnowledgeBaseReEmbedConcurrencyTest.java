package com.thinkxecai.service;

import com.thinkxecai.exception.BizException;
import com.thinkxecai.mapper.ChunkMapper;
import com.thinkxecai.mapper.KnowledgeBaseMapper;
import com.thinkxecai.model.entity.ChunkEntity;
import com.thinkxecai.model.vo.ReEmbedVO;
import com.thinkxecai.rag.embedding.EmbeddingIdentity;
import com.thinkxecai.rag.embedding.EmbeddingIdentitySource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;

/**
 * A re-embed against other writes to its knowledge base on other threads, with committed rows (document-ingestion,
 * ADR 081): its embedding calls hold no transaction, and while it stores its vectors under the knowledge base's
 * lock, deleting a document, uploading, and deleting the knowledge base wait for it. Also a document deletion whose
 * knowledge base goes while it waits for that lock. The store is held open at its
 * first vector update, before it has locked any chunk, so only the knowledge base's lock can make the others wait.
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class KnowledgeBaseReEmbedConcurrencyTest extends ServiceTestSupport {

    private static final String MARKER = "re-embed-concurrency-test";
    /** Run by the wrapped ChunkMapper before each updateEmbedding. */
    private static final AtomicReference<Runnable> BEFORE_UPDATE_EMBEDDING = new AtomicReference<>(() -> { });
    private static final EmbeddingIdentity CURRENT =
            new EmbeddingIdentity("ollama", "bge-m3", "sha256:one", 1024, "title-content");

    @Autowired
    private KnowledgeBaseFacadeService knowledgeBaseService;

    @Autowired
    private DocumentFacadeService documentService;

    @Autowired
    private ChunkMapper chunkMapper;

    @Autowired
    private KnowledgeBaseMapper knowledgeBaseMapper;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @MockitoBean
    private EmbeddingModel embeddingModel;

    @MockitoBean
    private EmbeddingIdentitySource identitySource;

    /** Counted down when the re-embed reaches its first vector update, with the knowledge base locked. */
    private final CountDownLatch storing = new CountDownLatch(1);
    /** Lets the held update go on. */
    private final CountDownLatch release = new CountDownLatch(1);

    @DynamicPropertySource
    static void useTemporaryStorage(DynamicPropertyRegistry registry) {
        registry.add("thinkxecai.document.storage-path", () -> {
            try {
                return Files.createTempDirectory("thinkxecai-re-embed-").toString();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }

    @BeforeEach
    void vectorsAndAHeldStore() {
        when(identitySource.current()).thenReturn(CURRENT);
        when(embeddingModel.embed(anyList())).thenAnswer(call -> {
            List<float[]> vectors = new ArrayList<>();
            for (int i = 0; i < ((List<?>) call.getArgument(0)).size(); i++) {
                vectors.add(unit(i));
            }
            return vectors;
        });
        AtomicBoolean first = new AtomicBoolean(true);
        BEFORE_UPDATE_EMBEDDING.set(() -> {
            if (first.getAndSet(false)) {
                storing.countDown();
                try {
                    assertThat(release.await(20, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
            }
        });
    }

    @AfterEach
    void removeCommittedRows() {
        release.countDown();
        BEFORE_UPDATE_EMBEDDING.set(() -> { });
        jdbcTemplate.update("DELETE FROM knowledge_base WHERE name = ?", MARKER);
    }

    /** Scenario "A re-embed is all or nothing": no database connection is held during an embedding call. */
    @Test
    void theEmbeddingCallsRunWithoutATransaction() {
        UUID kb = knowledgeBaseWithChunks(CURRENT, 2).kb();
        release.countDown();
        List<Boolean> inTransaction = new ArrayList<>();
        when(embeddingModel.embed(anyList())).thenAnswer(call -> {
            inTransaction.add(TransactionSynchronizationManager.isActualTransactionActive());
            return List.of(unit(0), unit(1));
        });

        knowledgeBaseService.reEmbed(kb);

        assertThat(inTransaction).containsExactly(false);
    }

    // Scenario: A document deleted during a re-embed (the deletion waits while the vectors are stored)
    @Test
    void deletingADocumentWaitsForTheStoreToCommit() throws Exception {
        Seeded seeded = knowledgeBaseWithChunks(CURRENT, 2);
        CompletableFuture<ReEmbedVO> reEmbed = CompletableFuture.supplyAsync(() -> knowledgeBaseService.reEmbed(seeded.kb()));
        assertThat(storing.await(20, TimeUnit.SECONDS)).isTrue();

        CompletableFuture<Void> delete = CompletableFuture.runAsync(() -> documentService.deleteDocument(seeded.doc()));

        assertWaiting(delete);
        release.countDown();
        assertThat(reEmbed.get(20, TimeUnit.SECONDS).chunks()).isEqualTo(2);
        delete.get(20, TimeUnit.SECONDS);
        assertThat(countRows("chunk_bge_m3", "kb_id = ?", seeded.kb())).isZero();
    }

    /** An upload with the same identity passes its first check, then waits to store. */
    @Test
    void anUploadWaitsForTheStoreToCommit() throws Exception {
        Seeded seeded = knowledgeBaseWithChunks(CURRENT, 2);
        CompletableFuture<ReEmbedVO> reEmbed = CompletableFuture.supplyAsync(() -> knowledgeBaseService.reEmbed(seeded.kb()));
        assertThat(storing.await(20, TimeUnit.SECONDS)).isTrue();

        CompletableFuture<Void> upload = CompletableFuture.runAsync(() -> documentService.uploadDocument(
                seeded.kb(), "new.md", "# Usage\nUse it.\n".getBytes(StandardCharsets.UTF_8)));

        assertWaiting(upload);
        release.countDown();
        assertThat(reEmbed.get(20, TimeUnit.SECONDS).chunks()).isEqualTo(2);
        upload.get(20, TimeUnit.SECONDS);
        assertThat(countRows("chunk_bge_m3", "kb_id = ?", seeded.kb())).isEqualTo(3);
    }

    // Scenario: A knowledge base deleted during a re-embed (the deletion waits while the vectors are stored)
    @Test
    void deletingTheKnowledgeBaseWaitsForTheStoreToCommit() throws Exception {
        Seeded seeded = knowledgeBaseWithChunks(CURRENT, 2);
        CompletableFuture<ReEmbedVO> reEmbed = CompletableFuture.supplyAsync(() -> knowledgeBaseService.reEmbed(seeded.kb()));
        assertThat(storing.await(20, TimeUnit.SECONDS)).isTrue();

        CompletableFuture<Void> delete = CompletableFuture.runAsync(() -> knowledgeBaseService.deleteKnowledgeBase(seeded.kb()));

        assertWaiting(delete);
        release.countDown();
        assertThat(reEmbed.get(20, TimeUnit.SECONDS).chunks()).isEqualTo(2);
        delete.get(20, TimeUnit.SECONDS);
        assertThat(countRows("knowledge_base", "id = ?", seeded.kb())).isZero();
    }

    /** A document whose knowledge base is deleted while its deletion waits for the knowledge base's lock is not found. */
    @Test
    void aDocumentWhoseKnowledgeBaseIsDeletedWhileItsDeletionWaitsIsNotFound() throws Exception {
        Seeded seeded = knowledgeBaseWithChunks(CURRENT, 1);
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch deleteTheKnowledgeBase = new CountDownLatch(1);
        CompletableFuture<Void> holder = CompletableFuture.runAsync(() -> transactionTemplate.executeWithoutResult(status -> {
            knowledgeBaseMapper.selectByIdForUpdate(seeded.kb());
            locked.countDown();
            try {
                assertThat(deleteTheKnowledgeBase.await(20, TimeUnit.SECONDS)).isTrue();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
            jdbcTemplate.update("DELETE FROM knowledge_base WHERE id = ?", seeded.kb());
        }));
        assertThat(locked.await(20, TimeUnit.SECONDS)).isTrue();

        CompletableFuture<Void> delete = CompletableFuture.runAsync(() -> documentService.deleteDocument(seeded.doc()));

        assertWaiting(delete);
        deleteTheKnowledgeBase.countDown();
        holder.get(20, TimeUnit.SECONDS);
        assertThatThrownBy(() -> delete.get(20, TimeUnit.SECONDS))
                .cause().isInstanceOf(BizException.class)
                .hasMessage("Document not found")
                .extracting("code").isEqualTo(404);
    }

    /** The other write has not finished half a second after it started, while the store is held. */
    private static void assertWaiting(CompletableFuture<?> write) {
        assertThatThrownBy(() -> write.get(500, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
    }

    private record Seeded(UUID kb, UUID doc) {
    }

    /**
     * Wraps the ChunkMapper bean so a test can hold a re-embed at its vector update. MyBatis mappers are proxies of
     * an interface, which a Mockito spy cannot call through to.
     */
    @TestConfiguration
    static class HoldableChunkMapper {

        @Bean
        static BeanPostProcessor holdBeforeUpdateEmbedding() {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String beanName) {
                    if (!(bean instanceof ChunkMapper real)) {
                        return bean;
                    }
                    return Proxy.newProxyInstance(ChunkMapper.class.getClassLoader(), new Class<?>[]{ChunkMapper.class},
                            (proxy, method, args) -> {
                                if (method.getName().equals("updateEmbedding")) {
                                    BEFORE_UPDATE_EMBEDDING.get().run();
                                }
                                try {
                                    return method.invoke(real, args);
                                } catch (InvocationTargetException e) {
                                    throw e.getCause();
                                }
                            });
                }
            };
        }

    }

    /** A committed knowledge base embedded with {@code identity}, holding one document with {@code chunks} chunks. */
    private Seeded knowledgeBaseWithChunks(EmbeddingIdentity identity, int chunks) {
        UUID kb = insertKnowledgeBase(MARKER);
        recordIdentity(kb, identity);
        UUID doc = insertDocument(kb, "guide.md");
        for (int i = 0; i < chunks; i++) {
            chunkMapper.insert(ChunkEntity.builder()
                    .kbId(kb).docId(doc).title("Section " + i).content("Text " + i).embedding(unit(1023))
                    .build());
        }
        return new Seeded(kb, doc);
    }

    private static float[] unit(int dimension) {
        float[] vector = new float[1024];
        vector[dimension] = 1f;
        return vector;
    }

}
