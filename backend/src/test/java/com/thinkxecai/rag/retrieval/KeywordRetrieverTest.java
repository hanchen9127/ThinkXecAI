package com.thinkxecai.rag.retrieval;

import com.thinkxecai.mapper.ChunkMapper;
import com.thinkxecai.mapper.DocumentMapper;
import com.thinkxecai.model.entity.ChunkEntity;
import com.thinkxecai.rag.embedding.EmbeddingIdentity;
import com.thinkxecai.service.ServiceTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Keyword candidates end to end on the real database (spec knowledge-retrieval, ADR 085): the metadata filter
 * read as for dense search, the knowledge bases kept to, and the keyword rank recorded.
 */
class KeywordRetrieverTest extends ServiceTestSupport {

    private static final int DIMENSIONS = 1024;
    private static final String QUERY = "退款";
    private static final LocalDate DATE = LocalDate.of(2026, 3, 1);

    /**
     * Farther than any orthogonal vector from every query with no negative entry, so these rows, rolled back but
     * kept in the vector index until a vacuum, never come before the rows a vector test wants (as in
     * ChunkKeywordSearchTest).
     */
    private static final float[] AWAY_FROM_EVERY_QUERY = awayFromEveryQuery();

    @Autowired
    private KeywordRetriever keyword;

    @MockitoSpyBean
    private ChunkMapper chunkMapper;

    @MockitoSpyBean
    private DocumentMapper documentMapper;

    @MockitoBean
    private EmbeddingModel embeddingModel;

    private UUID kb;

    @BeforeEach
    void setUp() {
        kb = insertKnowledgeBase("kb");
    }

    // Scenario: The rank is recorded as a keyword rank
    @Test
    void eachSectionCarriesItsRankAsAKeywordRankAndItsNames() {
        UUID doc = insertDocument(kb, "guide.md", null);
        ChunkEntity more = insertChunk(kb, doc, "两个", "退款 退款");
        ChunkEntity fewer = insertChunk(kb, doc, "一个", "退款");

        List<RetrievedChunk> results = keyword.candidates(QUERY, List.of(kb), MetadataFilter.NONE, 10);

        assertThat(results).containsExactly(
                new RetrievedChunk(more.getId(), doc, kb, "两个", "退款 退款", "guide.md", "kb", 1,
                        new Provenance(null, 1, null, null)),
                new RetrievedChunk(fewer.getId(), doc, kb, "一个", "退款", "guide.md", "kb", 2,
                        new Provenance(null, 2, null, null)));
    }

    @Test
    void aSectionWithoutContentHasEmptyContent() {
        insertChunk(kb, insertDocument(kb, "guide.md", null), "退款", null);

        assertThat(keyword.candidates(QUERY, List.of(kb), MetadataFilter.NONE, 10))
                .extracting(RetrievedChunk::content).containsExactly("");
    }

    // Scenario: A query without terms returns nothing (blank text is not searched)
    @Test
    void aBlankQueryReturnsNothingWithoutASearch() {
        insertChunk(kb, insertDocument(kb, "guide.md", null), "退款", "退款");

        assertThat(keyword.candidates("  \n ", List.of(kb), MetadataFilter.NONE, 10)).isEmpty();
        assertThat(keyword.candidates("", List.of(kb), filter(DATE, null, null, null), 10)).isEmpty();
        verify(chunkMapper, never()).searchKeywords(any(), any(), anyString(), anyInt());
        verify(documentMapper, never()).selectIdsByFilter(any(), any(), any(), any(), any());
    }

    // Scenario: A query without terms returns nothing (punctuation reaches the index and matches nothing)
    @Test
    void aQueryOfPunctuationOnlyReturnsNothing() {
        insertChunk(kb, insertDocument(kb, "guide.md", null), "退款", "退款，失败。");

        assertThat(keyword.candidates("，。！？", List.of(kb), MetadataFilter.NONE, 10)).isEmpty();
    }

    // Keyword search reads no vectors: it neither embeds the query nor checks the embedding identity (D7)
    @Test
    void aKnowledgeBaseOfAnotherEmbeddingIdentityIsStillSearchedWithoutEmbedding() {
        insertChunk(kb, insertDocument(kb, "guide.md", null), "退款", "退款");
        recordIdentity(kb, new EmbeddingIdentity("other-provider", "other-model", "sha256:other", 1024, "title"));

        assertThat(titles(MetadataFilter.NONE)).containsExactly("退款");
        verifyNoInteractions(embeddingModel);
    }

    // Scenario: Better matches in another knowledge base do not hide these (and none of them is returned)
    @Test
    void anotherKnowledgeBasesSectionsAreNotReturned() {
        UUID other = insertKnowledgeBase("other");
        insertChunk(other, insertDocument(other, "theirs.md", null), "退款 退款", "退款 退款 退款");
        insertChunk(kb, insertDocument(kb, "mine.md", null), "mine", "一次退款");

        assertThat(titles(MetadataFilter.NONE)).containsExactly("mine");
    }

    // Scenario: The filter's parts apply as in dense search (the date; the same documents as FilteredRetrievalTest)
    @Test
    void onlyDocumentsInForceOnTheDateAreReturned() {
        document("in force", "{\"effective_from\": \"2026-01-01\", \"effective_to\": \"2026-06-01\"}");
        document("later", "{\"effective_from\": \"2026-06-01\", \"effective_to\": null}");
        document("no dates", "{\"doc_id\": \"NO-DATES\"}");
        document("no front matter", null);

        assertThat(titles(filter(DATE, null, null, null)))
                .containsExactlyInAnyOrder("in force", "no dates", "no front matter");
    }

    @Test
    void theEndDateIsNotIncluded() {
        document("ends that day", "{\"effective_to\": \"2026-06-01\"}");
        document("no dates", "{}");

        assertThat(titles(filter(LocalDate.of(2026, 6, 1), null, null, null))).containsExactly("no dates");
    }

    @Test
    void anApiVersionMatchesListedVersionsAndAllSupported() {
        document("listed", "{\"api_versions\": [\"2026-01-01\"]}");
        document("another version", "{\"api_versions\": [\"2026-04-01\"]}");
        document("all supported", "{\"api_versions\": \"all_supported\"}");
        document("none", "{\"doc_id\": \"NONE\"}");

        assertThat(titles(filter(null, "2026-01-01", null, null)))
                .containsExactlyInAnyOrder("listed", "all supported", "none");
    }

    @Test
    void documentTypesKeepOnlyThoseTypes() {
        document("guide", "{\"doc_type\": \"guide\"}");
        document("rule", "{\"doc_type\": \"rule\"}");
        document("none", "{\"doc_id\": \"NONE\"}");
        document("no front matter", null);

        assertThat(titles(filter(null, null, List.of("guide", "faq"), null))).containsExactly("guide");
    }

    @Test
    void errorCodesMatchOnAnyOne() {
        document("one", "{\"error_codes\": [\"E-1001\"]}");
        document("two", "{\"error_codes\": [\"E-1002\", \"E-1003\"]}");
        document("empty", "{\"error_codes\": []}");
        document("none", "{\"doc_id\": \"NONE\"}");
        document("no front matter", null);

        assertThat(titles(filter(null, null, null, List.of("E-1001", "E-1003"))))
                .containsExactlyInAnyOrder("one", "two");
    }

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

    // Scenario: A filter no document meets returns nothing (and the index is not searched)
    @Test
    void aFilterNoDocumentMeetsReturnsNothingWithoutASearch() {
        document("guide", "{\"doc_type\": \"guide\"}");

        assertThat(titles(filter(null, null, List.of("faq"), null))).isEmpty();
        verify(chunkMapper, never()).searchKeywords(any(), any(), anyString(), anyInt());
    }

    // Scenario: Better matches that fail the filter do not hide matching ones
    @Test
    void betterMatchesThatFailTheFilterDoNotHideMatchingOnes() {
        UUID rule = insertDocument(kb, "rule.md", "{\"doc_type\": \"rule\"}");
        for (int i = 1; i <= 200; i++) {
            insertChunk(kb, rule, "退款 " + i, "退款 退款 退款");
        }
        UUID guide = insertDocument(kb, "guide.md", "{\"doc_type\": \"guide\"}");
        for (int i = 1; i <= 3; i++) {
            insertChunk(kb, guide, "guide " + i, "一次退款的说明，后面还有很长很长很长很长的文字");
        }

        List<RetrievedChunk> results = keyword.candidates(QUERY, List.of(kb), filter(null, null, List.of("guide"), null), 3);

        assertThat(results).hasSize(3).allSatisfy(chunk -> assertThat(chunk.documentId()).isEqualTo(guide));
    }

    // Scenario: Without a filter nothing is left out
    @Test
    void withoutAFilterDocumentsWithAndWithoutFrontMatterAreReturned() {
        document("with", "{\"doc_type\": \"guide\"}");
        document("without", null);

        assertThat(titles(MetadataFilter.NONE)).containsExactlyInAnyOrder("with", "without");
        verify(documentMapper, never()).selectIdsByFilter(any(), any(), any(), any(), any());
    }

    private List<String> titles(MetadataFilter filter) {
        return keyword.candidates(QUERY, List.of(kb), filter, 10).stream().map(RetrievedChunk::title).toList();
    }

    private static MetadataFilter filter(LocalDate effectiveAt, String apiVersion, List<String> docTypes,
                                         List<String> errorCodes) {
        return new MetadataFilter(effectiveAt, apiVersion, docTypes, errorCodes);
    }

    private void document(String title, String frontMatter) {
        document(kb, title, frontMatter);
    }

    /** A document with one section titled like it whose text holds the query's term; null stores no front matter. */
    private void document(UUID kbId, String title, String frontMatter) {
        insertChunk(kbId, insertDocument(kbId, title, frontMatter), title, "关于退款的说明");
    }

    private UUID insertDocument(UUID kbId, String name, String frontMatter) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO document (kb_id, name, source_metadata) VALUES (?, ?, ?::jsonb) RETURNING id",
                UUID.class, kbId, name, frontMatter);
    }

    private ChunkEntity insertChunk(UUID kbId, UUID docId, String title, String content) {
        ChunkEntity chunk = ChunkEntity.builder()
                .kbId(kbId).docId(docId).title(title).content(content).embedding(AWAY_FROM_EVERY_QUERY).build();
        chunkMapper.insert(chunk);
        return chunk;
    }

    private static float[] awayFromEveryQuery() {
        float[] embedding = new float[DIMENSIONS];
        Arrays.fill(embedding, -1f / 32);
        return embedding;
    }
}
