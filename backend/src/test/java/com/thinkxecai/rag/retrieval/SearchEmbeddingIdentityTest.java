package com.thinkxecai.rag.retrieval;

import com.thinkxecai.exception.EmbeddingIdentityMismatchException;
import com.thinkxecai.mapper.ChunkMapper;
import com.thinkxecai.model.entity.ChunkEntity;
import com.thinkxecai.rag.embedding.EmbeddingIdentity;
import com.thinkxecai.rag.embedding.EmbeddingIdentitySource;
import com.thinkxecai.service.ServiceTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.UUID;

import static com.thinkxecai.common.LogAssertions.assertWarned;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** A search fails when a knowledge base's embedding identity differs (knowledge-retrieval, ADR 078). */
@ExtendWith(OutputCaptureExtension.class)
class SearchEmbeddingIdentityTest extends ServiceTestSupport {

    private static final String QUERY = "query";
    private static final EmbeddingIdentity CURRENT =
            new EmbeddingIdentity("ollama", "bge-m3", "sha256:new", 1024, "title");
    private static final EmbeddingIdentity EARLIER =
            new EmbeddingIdentity("ollama", "bge-m3", "sha256:old", 1024, "title");

    @Autowired
    private NaiveRetrieval naive;

    @Autowired
    private ChunkMapper chunkMapper;

    @MockitoBean
    private EmbeddingModel embeddingModel;

    @MockitoBean
    private EmbeddingIdentitySource identitySource;

    @BeforeEach
    void currentIdentityAndQuery() {
        when(identitySource.current()).thenReturn(CURRENT);
        when(embeddingModel.embed(QUERY)).thenReturn(vector(0));
    }

    // Scenario: A matching knowledge base is searched as before
    @Test
    void aMatchingKnowledgeBaseIsSearchedAsBefore() {
        UUID kb = knowledgeBase("Policies", CURRENT, "Refunds");

        assertThat(search(kb)).extracting(RetrievedChunk::title).containsExactly("Refunds");
    }

    // Scenario: One mismatched knowledge base fails the whole search
    @Test
    void oneMismatchedKnowledgeBaseFailsTheWholeSearchWithoutEmbedding() {
        UUID matching = knowledgeBase("API docs", CURRENT, "Errors");
        UUID stale = knowledgeBase("Policies", EARLIER, "Refunds");

        assertThatThrownBy(() -> search(matching, stale)).isInstanceOf(EmbeddingIdentityMismatchException.class);

        verify(embeddingModel, never()).embed(anyString());
    }

    // Scenario: Each part of the identity is compared (every part on its own: EmbeddingIdentityTest)
    @Test
    void anotherEmbeddedTextFailsTheSearch() {
        UUID kb = knowledgeBase("Policies", new EmbeddingIdentity("ollama", "bge-m3", "sha256:new", 1024,
                "title_content"), "Refunds");

        assertThatThrownBy(() -> search(kb)).isInstanceOf(EmbeddingIdentityMismatchException.class);
    }

    // Scenario: A knowledge base with chunks but no identity fails the search
    @Test
    void aKnowledgeBaseWithChunksButNoIdentityFailsTheSearch() {
        UUID kb = knowledgeBase("Policies", null, "Refunds");

        assertThatThrownBy(() -> search(kb)).isInstanceOf(EmbeddingIdentityMismatchException.class);
    }

    // Scenario: An empty knowledge base never mismatches
    @Test
    void anEmptyKnowledgeBaseWithAnOutdatedIdentityNeverMismatches() {
        UUID matching = knowledgeBase("API docs", CURRENT, "Errors");
        UUID emptied = insertKnowledgeBase("Emptied");
        recordIdentity(emptied, EARLIER);

        assertThat(search(matching, emptied)).extracting(RetrievedChunk::title).containsExactly("Errors");
    }

    // Scenario: A filtered search that matches no document still checks the identity
    @Test
    void aFilterThatMatchesNoDocumentStillChecksTheIdentity() {
        UUID stale = knowledgeBase("Policies", EARLIER, "Refunds");
        MetadataFilter noDocument = new MetadataFilter(null, null, List.of("no-such-type"), List.of());

        assertThatThrownBy(() -> naive.retrieve(new RetrievalRequest(QUERY, List.of(stale), noDocument, 3)))
                .isInstanceOf(EmbeddingIdentityMismatchException.class);
        verify(embeddingModel, never()).embed(anyString());
    }

    @Test
    void aFilterThatMatchesNoDocumentOfAMatchingKnowledgeBaseReturnsNothing() {
        UUID kb = knowledgeBase("Policies", CURRENT, "Refunds");
        MetadataFilter noDocument = new MetadataFilter(null, null, List.of("no-such-type"), List.of());

        assertThat(naive.retrieve(new RetrievalRequest(QUERY, List.of(kb), noDocument, 3))).isEmpty();
    }

    // Scenario: The log names what differs
    @Test
    void theLogNamesTheKnowledgeBaseAndBothDigests(CapturedOutput output) {
        UUID matching = knowledgeBase("API docs", CURRENT, "Errors");
        UUID stale = knowledgeBase("Policies", EARLIER, "Refunds");

        assertThatThrownBy(() -> search(matching, stale))
                .hasMessageContaining("Policies (" + stale + ")")
                .hasMessageNotContaining("API docs");

        assertWarned(output, "Search refused: knowledge base Policies (" + stale + ")",
                "digest recorded sha256:old, current sha256:new");
        assertThat(output).doesNotContain("knowledge base API docs");
    }

    /** A knowledge base's name is a user's text: a line break in it cannot start a forged log line. */
    @Test
    void aLineBreakInAKnowledgeBaseNameCannotForgeALogLine(CapturedOutput output) {
        UUID stale = knowledgeBase("Policies\nFORGED log line", EARLIER, "Refunds");

        assertThatThrownBy(() -> search(stale)).hasMessageContaining("Policies\\nFORGED log line");

        assertWarned(output, "Search refused: knowledge base Policies\\nFORGED log line (" + stale + ")");
        assertThat(output.getAll().lines()).noneMatch(line -> line.startsWith("FORGED"));
    }

    // Scenario: A model the service does not list fails the search
    @Test
    void anIdentityThatCannotBeReadFailsTheSearch() {
        UUID kb = knowledgeBase("Policies", CURRENT, "Refunds");
        when(identitySource.current())
                .thenThrow(new IllegalStateException("Ollama does not list the embedding model bge-m3 with a digest"));

        assertThatThrownBy(() -> search(kb)).hasMessageContaining("does not list");
        verify(embeddingModel, never()).embed(anyString());
    }

    // Scenario: Vectors of another size fail the search
    @Test
    void aQueryVectorOfAnotherSizeFailsTheSearch() {
        UUID kb = knowledgeBase("Policies", CURRENT, "Refunds");
        when(embeddingModel.embed(QUERY)).thenReturn(new float[768]);

        assertThatThrownBy(() -> search(kb))
                .hasMessage("The embedding model returned a vector of 768 numbers; expected 1024");
    }

    private List<RetrievedChunk> search(UUID... kbIds) {
        return naive.retrieve(new RetrievalRequest(QUERY, List.of(kbIds), MetadataFilter.NONE, 3));
    }

    /** A knowledge base with one section, recorded with {@code identity} (null: none, as before V9). */
    private UUID knowledgeBase(String name, EmbeddingIdentity identity, String title) {
        UUID kb = insertKnowledgeBase(name);
        chunkMapper.insert(ChunkEntity.builder().kbId(kb).docId(insertDocument(kb, title + ".md"))
                .title(title).content(title + " content").embedding(vector(0)).build());
        if (identity != null) {
            recordIdentity(kb, identity);
        }
        return kb;
    }

    private static float[] vector(int dimension) {
        float[] v = new float[1024];
        v[dimension] = 1f;
        return v;
    }

}
