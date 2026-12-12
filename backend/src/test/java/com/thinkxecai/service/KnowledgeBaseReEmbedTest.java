package com.thinkxecai.service;

import com.thinkxecai.exception.BizException;
import com.thinkxecai.mapper.ChunkMapper;
import com.thinkxecai.mapper.KnowledgeBaseMapper;
import com.thinkxecai.model.entity.ChunkEntity;
import com.thinkxecai.model.vo.ReEmbedVO;
import com.thinkxecai.rag.embedding.EmbeddingIdentity;
import com.thinkxecai.rag.embedding.EmbeddingIdentitySource;
import com.thinkxecai.rag.retrieval.KeywordRetriever;
import com.thinkxecai.rag.retrieval.MetadataFilter;
import com.thinkxecai.rag.retrieval.RetrievedChunk;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Re-embedding a knowledge base in place (document-ingestion, ADR 081), against the real database; the embedding
 * model and the identity source are mocked. Each mocked vector is recorded with the text it was made from, so a
 * test can tell which text a stored vector came from.
 */
class KnowledgeBaseReEmbedTest extends ServiceTestSupport {

    private static final EmbeddingIdentity TITLE =
            new EmbeddingIdentity("ollama", "bge-m3", "sha256:one", 1024, "title");
    private static final EmbeddingIdentity TITLE_CONTENT =
            new EmbeddingIdentity("ollama", "bge-m3", "sha256:one", 1024, "title-content");
    private static final EmbeddingIdentity PATH_CONTENT =
            new EmbeddingIdentity("ollama", "bge-m3", "sha256:one", 1024, "path-content");

    @Autowired
    private KnowledgeBaseFacadeService knowledgeBaseFacadeService;

    @Autowired
    private DocumentFacadeService documentFacadeService;

    @Autowired
    private ChunkMapper chunkMapper;

    @Autowired
    private KnowledgeBaseMapper knowledgeBaseMapper;

    @Autowired
    private KeywordRetriever keywordRetriever;

    @MockitoBean
    private EmbeddingModel embeddingModel;

    @MockitoBean
    private EmbeddingIdentitySource identitySource;

    /** Each embedding request's texts, in order. */
    private final List<List<String>> requests = new ArrayList<>();
    /** The vector the mocked model gave each text. */
    private final Map<String, float[]> vectorOf = new HashMap<>();
    /** Run inside the first embedding request: what happens to the knowledge base meanwhile. */
    private final AtomicReference<Runnable> duringEmbedding = new AtomicReference<>(() -> { });

    @BeforeEach
    void recordingModel() {
        when(identitySource.current()).thenReturn(TITLE_CONTENT);
        when(embeddingModel.embed(anyList())).thenAnswer(call -> {
            List<String> texts = call.getArgument(0);
            requests.add(List.copyOf(texts));
            duringEmbedding.getAndSet(() -> { }).run();
            List<float[]> vectors = new ArrayList<>();
            for (String text : texts) {
                float[] vector = vectorFor(text);
                vectorOf.put(text, vector);
                vectors.add(vector);
            }
            return vectors;
        });
    }

    // Scenario: The keyword index follows the sections (a section re-embedded in place is found once, by its id)
    @Test
    void aReEmbeddedSectionIsFoundByKeywordsOnce() {
        UUID kb = insertKnowledgeBase("kb");
        recordIdentity(kb, TITLE);
        ChunkEntity refund = insertChunk(kb, insertDocument(kb, "guide.md"), "退款说明", "退款失败时请检查订单状态", null);

        assertThat(knowledgeBaseFacadeService.reEmbed(kb)).isEqualTo(new ReEmbedVO(kb.toString(), 1));
        assertStored(refund, "退款说明\n\n退款失败时请检查订单状态");
        assertThat(keywordRetriever.candidates("退款", List.of(kb), MetadataFilter.NONE, 10))
                .extracting(RetrievedChunk::chunkId).containsExactly(refund.getId());
    }

    // Scenario: Another input, the same chunks
    @Test
    void anotherInputKeepsEachChunkAndReplacesItsVector() {
        UUID kb = insertKnowledgeBase("kb");
        recordIdentity(kb, TITLE);
        UUID doc = insertDocument(kb, "guide.md");
        ChunkEntity install = insertChunk(kb, doc, "Install", "Run the installer.", new String[]{"Install"});
        ChunkEntity usage = insertChunk(kb, doc, "Usage", "Use it.", new String[]{"Usage"});

        ReEmbedVO answer = knowledgeBaseFacadeService.reEmbed(kb);

        assertThat(answer).isEqualTo(new ReEmbedVO(kb.toString(), 2));
        assertThat(requests).hasSize(1);
        assertThat(requests.get(0)).containsExactlyInAnyOrder("Install\n\nRun the installer.", "Usage\n\nUse it.");
        assertStored(install, "Install\n\nRun the installer.");
        assertStored(usage, "Usage\n\nUse it.");
        assertThat(countRows("chunk_bge_m3", "kb_id = ?", kb)).isEqualTo(2);
        assertSearchable(kb, TITLE_CONTENT);
    }

    @Test
    void pathContentEmbedsEachChunksStoredPathOrItsTitleWithoutOne() {
        when(identitySource.current()).thenReturn(PATH_CONTENT);
        UUID kb = insertKnowledgeBase("kb");
        recordIdentity(kb, TITLE);
        UUID doc = insertDocument(kb, "guide.md");
        ChunkEntity linux = insertChunk(kb, doc, "Linux", "Use the package.", new String[]{"Guide", "Install", "Linux"});
        ChunkEntity earlier = insertChunk(kb, doc, "Usage", "Use it.", null);

        knowledgeBaseFacadeService.reEmbed(kb);

        assertStored(linux, "Guide > Install > Linux\n\nUse the package.");
        assertStored(earlier, "Usage\n\nUse it.");
        assertSearchable(kb, PATH_CONTENT);
    }

    @Test
    void moreThan500ChunksAreEmbeddedInRequestsOfAtMost500() {
        UUID kb = insertKnowledgeBase("kb");
        recordIdentity(kb, TITLE);
        UUID doc = insertDocument(kb, "big.md");
        for (int i = 0; i < 501; i++) {
            insertChunk(kb, doc, "Section " + i, "Text " + i, null);
        }

        ReEmbedVO answer = knowledgeBaseFacadeService.reEmbed(kb);

        assertThat(answer.chunks()).isEqualTo(501);
        assertThat(requests).extracting(List::size).containsExactly(500, 1);
        assertThat(requests.stream().flatMap(List::stream).distinct().count()).isEqualTo(501);
    }

    // Scenario: An empty knowledge base
    @Test
    void anEmptyKnowledgeBaseCountsNoneCallsNothingAndKeepsItsIdentity() {
        UUID kb = insertKnowledgeBase("kb");
        recordIdentity(kb, TITLE);

        assertThat(knowledgeBaseFacadeService.reEmbed(kb)).isEqualTo(new ReEmbedVO(kb.toString(), 0));

        verify(embeddingModel, never()).embed(anyList());
        assertThat(recorded(kb).input()).isEqualTo("title");
    }

    // Scenario: An unknown knowledge base
    @Test
    void anUnknownKnowledgeBaseIsNotFound() {
        assertThatThrownBy(() -> knowledgeBaseFacadeService.reEmbed(UUID.randomUUID()))
                .isInstanceOf(BizException.class)
                .hasMessage("Knowledge base not found")
                .extracting("code").isEqualTo(404);
    }

    // Scenario: An earlier knowledge base is re-embedded
    @Test
    void aKnowledgeBaseWithChunksButNoIdentityRecordsTheCurrentOne() {
        UUID kb = insertKnowledgeBase("kb");
        insertChunk(kb, insertDocument(kb, "old.md"), "Intro", "Hello.", null);

        knowledgeBaseFacadeService.reEmbed(kb);

        assertSearchable(kb, TITLE_CONTENT);
    }

    // Scenario: The embedding service fails part way
    @Test
    void aFailingSecondRequestLeavesEveryVectorAndTheIdentityAsTheyWere() {
        UUID kb = insertKnowledgeBase("kb");
        recordIdentity(kb, TITLE);
        UUID doc = insertDocument(kb, "big.md");
        List<ChunkEntity> chunks = new ArrayList<>();
        for (int i = 0; i < 501; i++) {
            chunks.add(insertChunk(kb, doc, "Section " + i, "Text " + i, null));
        }
        when(embeddingModel.embed(anyList()))
                .thenAnswer(call -> ((List<?>) call.getArgument(0)).stream().map(text -> vectorFor((String) text)).toList())
                .thenThrow(new IllegalStateException("Ollama is gone"));

        assertThatThrownBy(() -> knowledgeBaseFacadeService.reEmbed(kb)).hasMessage("Ollama is gone");

        assertThat(chunks).allSatisfy(chunk ->
                assertThat(chunkMapper.selectById(chunk.getId()).getEmbedding()).containsExactly(chunk.getEmbedding()));
        assertThat(recorded(kb)).isEqualTo(TITLE);
    }

    // Scenario: A chunk stored during a re-embed
    @Test
    void aChunkStoredDuringTheEmbeddingRefusesTheReEmbedAndChangesNothing() {
        UUID kb = insertKnowledgeBase("kb");
        recordIdentity(kb, TITLE);
        UUID doc = insertDocument(kb, "guide.md");
        ChunkEntity before = insertChunk(kb, doc, "Install", "Run it.", null);
        AtomicReference<ChunkEntity> added = new AtomicReference<>();
        duringEmbedding.set(() -> added.set(insertChunk(kb, doc, "Usage", "Use it.", null)));

        assertThatThrownBy(() -> knowledgeBaseFacadeService.reEmbed(kb))
                .isInstanceOf(BizException.class)
                .hasMessage("kbId: sections were added to this knowledge base during the re-embed; re-embed it again")
                .extracting("code").isEqualTo(409);

        assertThat(chunkMapper.selectById(before.getId()).getEmbedding()).containsExactly(before.getEmbedding());
        assertThat(chunkMapper.selectById(added.get().getId()).getEmbedding()).containsExactly(added.get().getEmbedding());
        assertThat(recorded(kb)).isEqualTo(TITLE);
    }

    // Scenario: A document deleted during a re-embed
    @Test
    void aDocumentDeletedDuringTheEmbeddingStaysDeletedAndIsNotCounted() {
        UUID kb = insertKnowledgeBase("kb");
        recordIdentity(kb, TITLE);
        UUID kept = insertDocument(kb, "kept.md");
        UUID deleted = insertDocument(kb, "deleted.md");
        ChunkEntity keptChunk = insertChunk(kb, kept, "Kept", "Stays.", null);
        insertChunk(kb, deleted, "Gone", "Goes.", null);
        insertChunk(kb, deleted, "Gone too", "Goes too.", null);
        duringEmbedding.set(() -> documentFacadeService.deleteDocument(deleted));

        ReEmbedVO answer = knowledgeBaseFacadeService.reEmbed(kb);

        assertThat(answer.chunks()).isEqualTo(1);
        assertThat(countRows("document", "id = ?", deleted)).isZero();
        assertThat(countRows("chunk_bge_m3", "doc_id = ?", deleted)).isZero();
        assertStored(keptChunk, "Kept\n\nStays.");
    }

    // Scenario: A knowledge base deleted during a re-embed
    @Test
    void aKnowledgeBaseDeletedDuringTheEmbeddingIsNotFoundAndNothingIsStored() {
        UUID kb = insertKnowledgeBase("kb");
        recordIdentity(kb, TITLE);
        insertChunk(kb, insertDocument(kb, "guide.md"), "Install", "Run it.", null);
        duringEmbedding.set(() -> knowledgeBaseFacadeService.deleteKnowledgeBase(kb));

        assertThatThrownBy(() -> knowledgeBaseFacadeService.reEmbed(kb))
                .isInstanceOf(BizException.class)
                .extracting("code").isEqualTo(404);

        assertThat(countRows("knowledge_base", "id = ?", kb)).isZero();
        assertThat(countRows("chunk_bge_m3", "kb_id = ?", kb)).isZero();
    }

    // Scenario: An upload during a re-embed to a new input
    @Test
    void anUploadDuringAReEmbedToANewInputIsRefusedAndOneIdentityRemains() {
        UUID kb = insertKnowledgeBase("kb");
        recordIdentity(kb, TITLE);
        insertChunk(kb, insertDocument(kb, "guide.md"), "Install", "Run it.", null);
        AtomicReference<Throwable> upload = new AtomicReference<>();
        duringEmbedding.set(() -> {
            try {
                documentFacadeService.uploadDocument(kb, "new.md", "# Usage\nUse it.\n".getBytes(StandardCharsets.UTF_8));
            } catch (RuntimeException e) {
                upload.set(e);
            }
        });

        knowledgeBaseFacadeService.reEmbed(kb);

        assertThat(upload.get()).isInstanceOf(BizException.class).extracting("code").isEqualTo(409);
        assertThat(requests).hasSize(1);
        assertThat(countRows("document", "kb_id = ?", kb)).isEqualTo(1);
        assertSearchable(kb, TITLE_CONTENT);
    }

    private void assertStored(ChunkEntity chunk, String embeddedText) {
        ChunkEntity stored = chunkMapper.selectById(chunk.getId());
        assertThat(stored.getTitle()).isEqualTo(chunk.getTitle());
        assertThat(stored.getContent()).isEqualTo(chunk.getContent());
        assertThat(stored.getEmbedding()).isNotEqualTo(chunk.getEmbedding()).containsExactly(vectorOf.get(embeddedText));
    }

    /** The knowledge base records {@code identity}, and the identity check every search makes passes. */
    private void assertSearchable(UUID kb, EmbeddingIdentity identity) {
        assertThat(recorded(kb)).isEqualTo(identity);
        assertThat(knowledgeBaseMapper.selectIdentities(new UUID[]{kb})).singleElement()
                .satisfies(knowledgeBase -> assertThat(knowledgeBase.mismatches(identity)).isEmpty());
    }

    private EmbeddingIdentity recorded(UUID kb) {
        return knowledgeBaseMapper.selectIdentities(new UUID[]{kb}).get(0).recorded();
    }

    /** A chunk as an earlier upload stored it, with a vector no text maps to. */
    private ChunkEntity insertChunk(UUID kb, UUID doc, String title, String content, String[] headingPath) {
        float[] old = new float[1024];
        old[1023] = 1f;
        ChunkEntity chunk = ChunkEntity.builder()
                .kbId(kb).docId(doc).title(title).content(content).headingPath(headingPath).embedding(old)
                .build();
        chunkMapper.insert(chunk);
        return chunk;
    }

    /** A vector that differs by text (two of the first 1,023 dimensions, picked from the text's hash). */
    private static float[] vectorFor(String text) {
        float[] vector = new float[1024];
        int hash = text.hashCode();
        vector[Math.floorMod(hash, 1023)] = 0.6f;
        vector[Math.floorMod(hash >> 10, 1023)] += 0.8f;
        return vector;
    }

}
