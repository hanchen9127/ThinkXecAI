package com.thinkxecai.rag.retrieval;

import com.thinkxecai.mapper.ChunkMapper;
import com.thinkxecai.mapper.DocumentMapper;
import com.thinkxecai.model.entity.ChunkEntity;
import com.thinkxecai.service.ServiceTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * A search limited by its documents' front matter (ADR 075, spec knowledge-retrieval), end to end through the
 * Naive strategy and the real database: the filter selects the documents, the dense search keeps to their chunks.
 */
class FilteredRetrievalTest extends ServiceTestSupport {

    private static final int DIMENSIONS = 1024;
    private static final String QUERY = "query";
    private static final LocalDate DATE = LocalDate.of(2026, 3, 1);

    @Autowired
    private NaiveRetrieval naive;

    @MockitoSpyBean
    private ChunkMapper chunkMapper;

    @MockitoSpyBean
    private DocumentMapper documentMapper;

    @MockitoBean
    private EmbeddingModel embeddingModel;

    private UUID kb;
    /** Each new document's one chunk is a little farther from the query than the one before. */
    private int nextDistance;

    @BeforeEach
    void setUp() {
        when(embeddingModel.embed(QUERY)).thenReturn(vector(20, 1f));
        kb = insertKnowledgeBase("kb");
    }

    // Scenario: Only documents in force on the date are returned
    @Test
    void onlyDocumentsInForceOnTheDateAreReturned() {
        document("in force", "{\"effective_from\": \"2026-01-01\", \"effective_to\": \"2026-06-01\"}");
        document("later", "{\"effective_from\": \"2026-06-01\", \"effective_to\": null}");
        document("no dates", "{\"doc_id\": \"NO-DATES\"}");
        document("no front matter", null);

        assertThat(titles(filter(DATE, null, null, null)))
                .containsExactly("in force", "no dates", "no front matter");
    }

    @Test
    void theStartDateIsIncluded() {
        document("starts that day", "{\"effective_from\": \"2026-03-01\"}");

        assertThat(titles(filter(DATE, null, null, null))).containsExactly("starts that day");
    }

    // Scenario: The end date is not included
    @Test
    void theEndDateIsNotIncluded() {
        document("ends that day", "{\"effective_to\": \"2026-06-01\"}");
        document("no dates", "{}");

        assertThat(titles(filter(LocalDate.of(2026, 6, 1), null, null, null))).containsExactly("no dates");
    }

    // Scenario: An API version matches listed versions and all supported
    @Test
    void anApiVersionMatchesListedVersionsAndAllSupported() {
        document("listed", "{\"api_versions\": [\"2026-01-01\"]}");
        document("another version", "{\"api_versions\": [\"2026-04-01\"]}");
        document("all supported", "{\"api_versions\": \"all_supported\"}");
        document("none", "{\"doc_id\": \"NONE\"}");

        assertThat(titles(filter(null, "2026-01-01", null, null)))
                .containsExactly("listed", "all supported", "none");
    }

    // Scenario: Document types keep only those types
    @Test
    void documentTypesKeepOnlyThoseTypes() {
        document("guide", "{\"doc_type\": \"guide\"}");
        document("rule", "{\"doc_type\": \"rule\"}");
        document("none", "{\"doc_id\": \"NONE\"}");
        document("no front matter", null);

        assertThat(titles(filter(null, null, List.of("guide", "faq"), null))).containsExactly("guide");
    }

    // Scenario: Error codes match on any one
    @Test
    void errorCodesMatchOnAnyOne() {
        document("one", "{\"error_codes\": [\"E-1001\"]}");
        document("two", "{\"error_codes\": [\"E-1002\", \"E-1003\"]}");
        document("empty", "{\"error_codes\": []}");
        document("none", "{\"doc_id\": \"NONE\"}");
        document("no front matter", null);

        assertThat(titles(filter(null, null, null, List.of("E-1001", "E-1003")))).containsExactly("one", "two");
    }

    // Scenario: All parts must hold together
    @Test
    void allPartsMustHoldTogether() {
        document("date only", "{\"effective_from\": \"2026-01-01\", \"doc_type\": \"rule\"}");
        document("both", "{\"effective_from\": \"2026-01-01\", \"doc_type\": \"guide\"}");
        document("type only", "{\"effective_from\": \"2026-06-01\", \"doc_type\": \"guide\"}");

        assertThat(titles(filter(DATE, null, List.of("guide"), null))).containsExactly("both");
    }

    @Test
    void anotherKnowledgeBasesMatchingDocumentsAreNotReturned() {
        UUID other = insertKnowledgeBase("other");
        document(other, "theirs", "{\"doc_type\": \"guide\"}");
        document("mine", "{\"doc_type\": \"guide\"}");

        assertThat(titles(filter(null, null, List.of("guide"), null))).containsExactly("mine");
    }

    // Scenario: A filter no document meets returns nothing
    @Test
    void aFilterNoDocumentMeetsReturnsNothingWithoutEmbeddingTheQuery() {
        document("guide", "{\"doc_type\": \"guide\"}");

        assertThat(naive.retrieve(request(filter(null, null, List.of("faq"), null), 10))).isEmpty();
        verify(embeddingModel, never()).embed(anyString());
        verify(chunkMapper, never()).searchSimilar(any(), any(), any(), anyInt());
    }

    // Scenario: Without a filter nothing is left out
    @Test
    void withoutAFilterNothingIsLeftOut() {
        document("with front matter", "{\"doc_type\": \"rule\"}");
        document("without front matter", null);
        document("with another", "{\"doc_type\": \"guide\"}");

        assertThat(titles(MetadataFilter.NONE))
                .containsExactly("with front matter", "without front matter", "with another");
        verify(documentMapper, never()).selectIdsByFilter(any(), any(), any(), any(), any());
    }

    // Scenario: Nearer chunks that fail the filter do not hide matching ones
    @Test
    void nearerChunksThatFailTheFilterDoNotHideMatchingOnes() {
        insertCrowdedDocuments();
        forceTheHnswIndexScan();

        assertThat(naive.retrieve(request(filter(null, null, List.of("guide"), null), 3)))
                .extracting(RetrievedChunk::title).containsExactly("guide 1", "guide 2", "guide 3");
    }

    /** Proves the setup above: the same index scan without strict ordering finds none of the 3 guide chunks. */
    @Test
    void withoutStrictOrderTheSameIndexScanReturnsNoGuideChunk() {
        UUID guide = insertCrowdedDocuments();
        forceTheHnswIndexScan();

        assertThat(chunkMapper.searchSimilar(new UUID[]{kb}, new UUID[]{guide}, crowdedQuery(), 3)).isEmpty();
    }

    private List<String> titles(MetadataFilter filter) {
        return naive.retrieve(request(filter, 10)).stream().map(RetrievedChunk::title).toList();
    }

    private static MetadataFilter filter(LocalDate effectiveAt, String apiVersion, List<String> docTypes,
                                         List<String> errorCodes) {
        return new MetadataFilter(effectiveAt, apiVersion, docTypes, errorCodes);
    }

    private RetrievalRequest request(MetadataFilter filter, int k) {
        return new RetrievalRequest(QUERY, List.of(kb), filter, k);
    }

    private void document(String title, String frontMatter) {
        document(kb, title, frontMatter);
    }

    /** A document with one chunk titled like it; a null front matter stores none. */
    private void document(UUID kbId, String title, String frontMatter) {
        UUID doc = insertDocument(kbId, title, frontMatter);
        nextDistance++;
        insertChunk(kbId, doc, title, vector(20, 1f, 21, nextDistance / 100f));
    }

    private UUID insertDocument(UUID kbId, String name, String frontMatter) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO document (kb_id, name, source_metadata) VALUES (?, ?, ?::jsonb) RETURNING id",
                UUID.class, kbId, name, frontMatter);
    }

    /**
     * 200 chunks of a rule document right next to the query (within 0.2), and 3 of a guide document farther away
     * (about 0.76), in one knowledge base (as NaiveRetrievalTest's crowded neighbourhood). Returns the guide
     * document; its chunks are "guide 1" < "guide 2" < "guide 3" by distance to the query.
     * <p>
     * The query points along a negative axis. Rows other tests insert are rolled back but stay in the HNSW index
     * until VACUUM, and dead rows between the rule and the guide chunks can end the strict-order scan before it
     * reaches the guides. Every other test's vector either has no negative entry in dimension 30, which puts it
     * at least 1 from this query, or is far from it (the random vector of ChunkMapperTest, about 18 away), so
     * none of them comes between the rule and the guide chunks, whatever those tests leave behind.
     */
    private UUID insertCrowdedDocuments() {
        when(embeddingModel.embed(QUERY)).thenReturn(crowdedQuery());
        UUID rule = insertDocument(kb, "rule.md", "{\"doc_type\": \"rule\"}");
        for (int i = 1; i <= 200; i++) {
            insertChunk(kb, rule, "rule " + i, vector(30, -1f, 31, i / 1000f));
        }
        UUID guide = insertDocument(kb, "guide.md", "{\"doc_type\": \"guide\"}");
        for (int i = 1; i <= 3; i++) {
            insertChunk(kb, guide, "guide " + i, vector(30, -0.7f, 32, 0.7f, 33, i / 1000f));
        }
        return guide;
    }

    private static float[] crowdedQuery() {
        return vector(30, -1f);
    }

    /** As NaiveRetrievalTest: with sorting disabled the only way to return rows by distance is the HNSW index. */
    private void forceTheHnswIndexScan() {
        jdbcTemplate.execute("SET LOCAL enable_sort = off");
    }

    private void insertChunk(UUID kbId, UUID docId, String title, float[] embedding) {
        chunkMapper.insert(ChunkEntity.builder()
                .kbId(kbId).docId(docId).title(title).content(title + " content").embedding(embedding).build());
        recordTestIdentity(kbId);
    }

    /** A 1024-dimension vector from (dimension, value) pairs; all other entries are 0. */
    private static float[] vector(Object... dimensionValuePairs) {
        float[] v = new float[DIMENSIONS];
        for (int i = 0; i < dimensionValuePairs.length; i += 2) {
            v[(int) dimensionValuePairs[i]] = (float) dimensionValuePairs[i + 1];
        }
        return v;
    }

}
