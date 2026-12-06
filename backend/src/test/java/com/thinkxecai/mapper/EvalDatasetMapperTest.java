package com.thinkxecai.mapper;

import com.thinkxecai.model.entity.EvalDatasetEntity;
import com.thinkxecai.model.entity.EvalDatasetKbEntity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EvalDatasetMapperTest extends MapperTestSupport {

    @Autowired
    private EvalDatasetMapper mapper;

    @Test
    void aBenchmarkDatasetIsFoundByItsRelease() {
        EvalDatasetEntity dataset = benchmark("release-a");
        mapper.insert(dataset);

        EvalDatasetEntity found = mapper.selectByReleaseId("release-a");
        assertThat(found.getId()).isEqualTo(dataset.getId());
        assertThat(found.getSource()).isEqualTo("BENCHMARK");
        assertThat(found.getManifestSha256()).isEqualTo("abc123");
        assertThat(found.getCreatedAt()).isNotNull();
        assertThat(mapper.selectByReleaseId("release-b")).isNull();
    }

    @Test
    void aReleaseIdBelongsToOneDataset() {
        mapper.insert(benchmark("release-a"));

        assertThatThrownBy(() -> mapper.insert(benchmark("release-a"))).isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void aBenchmarkDatasetWithoutItsReleaseIsRefused() {
        EvalDatasetEntity noRelease = EvalDatasetEntity.builder().name("n").source("BENCHMARK").build();

        assertThatThrownBy(() -> mapper.insert(noRelease)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void aManualDatasetNeedsNoRelease() {
        EvalDatasetEntity manual = EvalDatasetEntity.builder().name("mine").source("MANUAL").build();
        mapper.insert(manual);

        assertThat(manual.getId()).isNotNull();
    }

    @Test
    void corpusRowsAreListedByCorpusAndGoWithTheirKnowledgeBase() {
        EvalDatasetEntity dataset = benchmark("release-a");
        mapper.insert(dataset);
        UUID guides = insertKnowledgeBase("guides");
        UUID policies = insertKnowledgeBase("policies");
        mapper.insertKb(new EvalDatasetKbEntity(dataset.getId(), "policies", policies, "search_policies"));
        mapper.insertKb(new EvalDatasetKbEntity(dataset.getId(), "guides", guides, "search_guides"));

        assertThat(mapper.listKbs(dataset.getId()))
                .extracting(EvalDatasetKbEntity::getCorpus, EvalDatasetKbEntity::getToolName)
                .containsExactly(tuple("guides", "search_guides"), tuple("policies", "search_policies"));

        jdbcTemplate.update("DELETE FROM knowledge_base WHERE id = ?", guides);
        // Read with JdbcTemplate: MyBatis would answer the same select from its session cache.
        assertThat(countRows("eval_dataset_kb", "dataset_id = ? AND corpus = 'guides'", dataset.getId())).isZero();
        assertThat(countRows("eval_dataset_kb", "dataset_id = ?", dataset.getId())).isEqualTo(1);
    }

    @Test
    void aCorpusAppearsOncePerDataset() {
        EvalDatasetEntity dataset = benchmark("release-a");
        mapper.insert(dataset);
        mapper.insertKb(new EvalDatasetKbEntity(dataset.getId(), "guides", insertKnowledgeBase("a"), "t"));

        assertThatThrownBy(() -> mapper.insertKb(
                new EvalDatasetKbEntity(dataset.getId(), "guides", insertKnowledgeBase("b"), "t")))
                .isInstanceOf(DuplicateKeyException.class);
    }

    static EvalDatasetEntity benchmark(String releaseId) {
        return EvalDatasetEntity.builder().name(releaseId).source("BENCHMARK").releaseId(releaseId)
                .manifestSha256("abc123").build();
    }
}
