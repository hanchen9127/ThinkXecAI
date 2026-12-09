package com.thinkxecai.mapper;

import java.util.List;
import com.thinkxecai.model.entity.EvalDatasetSummaryEntity;
import com.thinkxecai.model.entity.EvalDatasetKbNameEntity;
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


    // Scenario: The imported fixture is listed (its counts by alignment and its knowledge bases)
    @Test
    void datasetsAreListedNewestFirstWithTheirCaseCountsAndKnowledgeBases() {
        EvalDatasetEntity older = benchmark("release-a");
        mapper.insert(older);
        EvalDatasetEntity newer = benchmark("release-b");
        mapper.insert(newer);
        jdbcTemplate.update("UPDATE eval_dataset SET created_at = now() - interval '1 day' WHERE id = ?", older.getId());
        insertCase(newer.getId(), "Q-1", "ALIGNED");
        insertCase(newer.getId(), "Q-2", "PARTIAL");
        insertCase(newer.getId(), "Q-3", "ALIGNED");
        UUID policies = insertKnowledgeBase("policies kb");
        UUID guides = insertKnowledgeBase("guides kb");
        mapper.insertKb(new EvalDatasetKbEntity(newer.getId(), "policies", policies, "search_policies"));
        mapper.insertKb(new EvalDatasetKbEntity(newer.getId(), "guides", guides, "search_guides"));

        List<EvalDatasetSummaryEntity> mine = mapper.listSummaries().stream()
                .filter(d -> d.getId().equals(older.getId()) || d.getId().equals(newer.getId())).toList();
        assertThat(mine).extracting(EvalDatasetSummaryEntity::getId).containsExactly(newer.getId(), older.getId());
        assertThat(mine.get(0)).extracting(EvalDatasetSummaryEntity::getCases, EvalDatasetSummaryEntity::getAlignedCases,
                EvalDatasetSummaryEntity::getPartialCases).containsExactly(3, 2, 1);
        assertThat(mine.get(1)).extracting(EvalDatasetSummaryEntity::getCases, EvalDatasetSummaryEntity::getAlignedCases,
                EvalDatasetSummaryEntity::getPartialCases).containsExactly(0, 0, 0);
        assertThat(mapper.selectSummary(newer.getId()).getReleaseId()).isEqualTo("release-b");
        assertThat(mapper.selectSummary(UUID.randomUUID())).isNull();

        assertThat(mapper.listKbNames(newer.getId()))
                .extracting(EvalDatasetKbNameEntity::getKbId, EvalDatasetKbNameEntity::getKbName)
                .containsExactly(tuple(guides, "guides kb"), tuple(policies, "policies kb"));
        assertThat(mapper.listKbNames(null)).extracting(EvalDatasetKbNameEntity::getDatasetId)
                .contains(newer.getId()).doesNotContain(older.getId());
    }

    private void insertCase(UUID dataset, String externalId, String alignment) {
        jdbcTemplate.update("""
                INSERT INTO eval_case (dataset_id, external_id, question, question_type, difficulty, split,
                                       alignment_status, source)
                VALUES (?, ?, 'q', 'SIMPLE_RETRIEVAL', 1, 'DEV', ?, 'BENCHMARK')""", dataset, externalId, alignment);
    }
}
