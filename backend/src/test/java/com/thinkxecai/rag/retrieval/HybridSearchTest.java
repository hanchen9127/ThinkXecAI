package com.thinkxecai.rag.retrieval;

import com.thinkxecai.mapper.ChunkMapper;
import com.thinkxecai.model.entity.ChunkEntity;
import com.thinkxecai.service.ServiceTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * The hybrid strategy as the application builds it (ADR 087), with both real searches on the database. Only the
 * embedding model and the re-ranker, which keeps the fused order here, are replaced.
 */
class HybridSearchTest extends ServiceTestSupport {

    private static final String QUERY = "退款 ERR_4012";

    @Autowired
    private RetrievalStrategyRegistry strategies;

    @Autowired
    private KeywordRetriever keyword;

    @Autowired
    private ChunkMapper chunkMapper;

    @MockitoBean
    private EmbeddingModel embeddingModel;

    @MockitoBean
    private Reranker reranker;

    private UUID kb;

    @BeforeEach
    void setUp() {
        when(embeddingModel.embed(QUERY)).thenReturn(unitVector(0f));
        when(reranker.rerank(anyString(), any(), anyInt())).thenAnswer(call -> call.<List<RetrievedChunk>>getArgument(1)
                .stream().limit(call.<Integer>getArgument(2)).toList());
        kb = insertKnowledgeBase("kb");
        recordTestIdentity(kb);
    }

    @Test
    void aSectionBothSearchesFindIsFirstWithBothRanksAndItsFusedScore() {
        UUID doc = insertDocument(kb, "guide.md");
        chunk(doc, "near", "nothing shared", 0.1f);
        chunk(doc, "both", "ERR_4012", 0.2f);

        List<RetrievedChunk> result = search(MetadataFilter.NONE);

        assertThat(result).extracting(RetrievedChunk::title).containsExactly("both", "near");
        assertThat(result.get(0).provenance()).isEqualTo(new Provenance(2, 1, 1.0 / 62 + 1.0 / 61, null));
        assertThat(result.get(1).provenance()).isEqualTo(new Provenance(1, null, 1.0 / 61, null));
    }

    // Scenario: Each section's heading path and text are scored (the path as both searches read it)
    @Test
    void theRerankerGetsTheStoredHeadingPathFromEitherSearch() {
        UUID doc = insertDocument(kb, "guide.md");
        chunk(doc, "near", "nothing shared", 0.1f);
        chunk(doc, "words", "ERR_4012", 0.2f);
        jdbcTemplate.update("UPDATE chunk_bge_m3 SET heading_path = ARRAY['Guide', title] WHERE title = 'words' AND kb_id = ?",
                kb);

        assertThat(search(MetadataFilter.NONE)).extracting(RetrievedChunk::title, RetrievedChunk::headingPath)
                .containsExactly(tuple("words", List.of("Guide", "words")), tuple("near", List.of("near")));
        assertThat(strategies.get("naive").retrieve(new RetrievalRequest(QUERY, List.of(kb), MetadataFilter.NONE, 3)))
                .extracting(RetrievedChunk::headingPath).containsExactly(List.of("near"), List.of("Guide", "words"));
        assertThat(keyword.candidates(QUERY, List.of(kb), MetadataFilter.NONE, 3))
                .extracting(RetrievedChunk::headingPath).containsExactly(List.of("Guide", "words"));
    }

    // Scenario: The filter applies to both searches
    @Test
    void theFilterAppliesToBothSearches() {
        UUID guide = insertDocument(kb, "guide.md");
        UUID rule = insertDocument(kb, "rule.md");
        jdbcTemplate.update("UPDATE document SET source_metadata = '{\"doc_type\": \"guide\"}' WHERE id = ?", guide);
        jdbcTemplate.update("UPDATE document SET source_metadata = '{\"doc_type\": \"rule\"}' WHERE id = ?", rule);
        chunk(guide, "guide", "退款", 0.3f);
        chunk(rule, "rule near", "nothing shared", 0.1f);
        chunk(rule, "rule words", "退款 ERR_4012", 0.2f);

        assertThat(search(new MetadataFilter(null, null, List.of("guide"), null)))
                .extracting(RetrievedChunk::title).containsExactly("guide");
    }

    // Scenario: Neither search finds anything (an empty list is not sent to the service: CrossEncoderRerankerTest)
    @Test
    void aKnowledgeBaseWithoutSectionsGivesAnEmptyResult() {
        assertThat(search(MetadataFilter.NONE)).isEmpty();
    }

    /** Read from the file itself, as a local run may override settings. */
    @Test
    void theDefaultsAreTheMeasuredCountsAndKIsTheSameForBothModes() throws IOException {
        PropertySource<?> yaml = new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yaml")).get(0);

        assertThat(yaml.getProperty("thinkxecai.rag.hybrid.candidates")).isEqualTo(50);
        assertThat(yaml.getProperty("thinkxecai.rag.hybrid.rerank-candidates"))
                .isEqualTo("${THINKXECAI_HYBRID_RERANK_CANDIDATES:20}");
        assertThat(yaml.getProperty("thinkxecai.rag.hybrid.k")).isEqualTo(10);
        assertThat(yaml.getProperty("thinkxecai.rag.naive.k")).isEqualTo(10);
    }

    private List<RetrievedChunk> search(MetadataFilter filter) {
        return strategies.get("hybrid").retrieve(new RetrievalRequest(QUERY, List.of(kb), filter, 3));
    }

    private void chunk(UUID doc, String title, String content, float away) {
        chunkMapper.insert(ChunkEntity.builder().kbId(kb).docId(doc).title(title).content(content)
                .embedding(unitVector(away)).build());
    }

}
