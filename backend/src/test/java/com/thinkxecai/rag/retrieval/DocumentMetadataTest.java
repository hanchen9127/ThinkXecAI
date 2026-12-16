package com.thinkxecai.rag.retrieval;

import com.thinkxecai.mapper.ChunkMapper;
import com.thinkxecai.model.entity.ChunkEntity;
import com.thinkxecai.service.ServiceTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/** The metadata a found section carries from its document's front matter, the same from both searches (ADR 091). */
class DocumentMetadataTest extends ServiceTestSupport {

    private static final String TERM = "refund";

    @Autowired
    private DenseRetriever dense;

    @Autowired
    private KeywordRetriever keyword;

    @Autowired
    private ChunkMapper chunkMapper;

    @MockitoBean
    private EmbeddingModel embeddingModel;

    @BeforeEach
    void theQueryIsNearEverySection() {
        when(embeddingModel.embed(anyString())).thenReturn(ANY_EMBEDDING);
    }

    // Scenario: A document with front matter
    @Test
    void everyFieldIsReadFromTheFrontMatter() {
        assertFound("""
                {"doc_id": "D-1", "doc_type": "policy", "effective_from": "2026-03-01", "effective_to": "2026-09-01",
                 "api_versions": ["v2", "v1"], "error_codes": ["E42", "E7"], "authority": "official"}""",
                new DocumentMetadata("policy", LocalDate.of(2026, 3, 1), LocalDate.of(2026, 9, 1),
                        List.of("v2", "v1"), List.of("E42", "E7")));
    }

    @Test
    void aFieldTheFrontMatterLeavesOutOrEmptyIsNullOrEmpty() {
        assertFound("{\"doc_type\": \"policy\", \"effective_to\": null, \"error_codes\": []}",
                new DocumentMetadata("policy", null, null, List.of(), List.of()));
    }

    // Scenario: A document for every supported version
    @Test
    void allSupportedVersionsAreTheOneValue() {
        assertFound("{\"api_versions\": \"all_supported\"}",
                new DocumentMetadata(null, null, null, List.of("all_supported"), List.of()));
    }

    // Scenario: A document without front matter
    @Test
    void noFrontMatterOrNoneOfItsFieldsIsNoMetadata() {
        assertFound(null, null);
        assertFound("{\"doc_id\": \"D-1\", \"effective_to\": null, \"error_codes\": []}", null);
    }

    private void assertFound(String frontMatter, DocumentMetadata expected) {
        UUID kb = insertKnowledgeBase("kb");
        UUID doc = jdbcTemplate.queryForObject(
                "INSERT INTO document (kb_id, name, source_metadata) VALUES (?, 'guide.md', ?::jsonb) RETURNING id",
                UUID.class, kb, frontMatter);
        chunkMapper.insert(ChunkEntity.builder().kbId(kb).docId(doc).title("Refunds").content(TERM)
                .embedding(ANY_EMBEDDING).build());
        recordTestIdentity(kb);

        for (Retriever search : List.of(dense, keyword)) {
            assertThat(search.candidates(TERM, List.of(kb), MetadataFilter.NONE, 10)).as(search.getClass().getSimpleName())
                    .singleElement().satisfies(found -> assertThat(found.metadata()).isEqualTo(expected));
        }
    }

}
