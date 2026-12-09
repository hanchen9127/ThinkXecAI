package com.thinkxecai.mapper;

import com.thinkxecai.model.entity.EvalCaseSummaryEntity;
import com.thinkxecai.model.entity.EvalCaseEntity;
import com.thinkxecai.model.entity.EvalDatasetEntity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EvalCaseMapperTest extends MapperTestSupport {

    @Autowired
    private EvalCaseMapper mapper;

    @Autowired
    private EvalDatasetMapper datasets;

    @Test
    void aCaseKeepsEveryField() {
        UUID dataset = dataset("release-a");
        EvalCaseEntity inserted = sample(dataset, "Q-1").build();
        assertThat(mapper.insertIfAbsent(inserted)).isEqualTo(1);

        EvalCaseEntity read = mapper.listByDatasetId(dataset).get(0);
        assertThat(read.getId()).isEqualTo(inserted.getId());
        assertThat(read).usingRecursiveComparison()
                .ignoringFields("id", "createdAt", "asOf", "requiredAssertions", "expectedEvidence", "conversation",
                        "sourceRecord", "status")
                .isEqualTo(inserted);
        assertThat(read.getAsOf().toInstant()).isEqualTo(inserted.getAsOf().toInstant());
        assertThat(read.getRequiredAssertions()).isEqualTo("[{\"text\": \"two bikes\", \"assertionId\": \"A-1\"}]");
        assertThat(read.getConversation()).isEqualTo("{\"mode\": \"progressive_disclosure\"}");
        assertThat(read.getSourceRecord()).isEqualTo("{\"question_id\": \"Q-1\"}");
        assertThat(read.getStatus()).isEqualTo("ACTIVE");
        assertThat(read.getCreatedAt()).isNotNull();
    }

    @Test
    void anExternalIdIsUniqueInItsDatasetAndAnExistingCaseIsKept() {
        UUID dataset = dataset("release-a");
        mapper.insertIfAbsent(sample(dataset, "Q-1").build());

        assertThat(mapper.insertIfAbsent(sample(dataset, "Q-1").question("another question").build())).isZero();
        assertThat(mapper.listByDatasetId(dataset)).extracting(EvalCaseEntity::getQuestion)
                .containsExactly("How many bikes?");
    }

    @Test
    void theSameExternalIdMayBeInAnotherDataset() {
        mapper.insertIfAbsent(sample(dataset("release-a"), "Q-1").build());

        assertThat(mapper.insertIfAbsent(sample(dataset("release-b"), "Q-1").build())).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 6})
    void aDifficultyOutsideOneToFiveIsRefused(int difficulty) {
        EvalCaseEntity outside = sample(dataset("release-a"), "Q-1").difficulty(difficulty).build();

        assertThatThrownBy(() -> mapper.insertIfAbsent(outside)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void anUnknownQuestionTypeIsRefused() {
        EvalCaseEntity unknown = sample(dataset("release-a"), "Q-1").questionType("OPEN_ENDED").build();

        assertThatThrownBy(() -> mapper.insertIfAbsent(unknown)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void anUnknownSplitIsRefused() {
        EvalCaseEntity unknown = sample(dataset("release-a"), "Q-1").split("TRAIN").build();

        assertThatThrownBy(() -> mapper.insertIfAbsent(unknown)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void alignmentIsUpdated() {
        UUID dataset = dataset("release-a");
        EvalCaseEntity inserted = sample(dataset, "Q-1").build();
        mapper.insertIfAbsent(inserted);

        mapper.updateAlignment(inserted.getId(), "{\"documents\": [], \"records\": [\"sql:x\"]}", "PARTIAL");

        EvalCaseEntity read = mapper.listByDatasetId(dataset).get(0);
        assertThat(read.getAlignmentStatus()).isEqualTo("PARTIAL");
        assertThat(read.getExpectedEvidence()).isEqualTo("{\"records\": [\"sql:x\"], \"documents\": []}");
    }

    @Test
    void casesAreListedByExternalIdAndGoWithTheirDataset() {
        UUID dataset = dataset("release-a");
        mapper.insertIfAbsent(sample(dataset, "Q-2").build());
        mapper.insertIfAbsent(sample(dataset, "Q-1").build());
        assertThat(mapper.listByDatasetId(dataset)).extracting(EvalCaseEntity::getExternalId)
                .containsExactly("Q-1", "Q-2");

        jdbcTemplate.update("DELETE FROM eval_dataset WHERE id = ?", dataset);
        assertThat(countRows("eval_case", "dataset_id = ?", dataset)).isZero();
    }

    @Test
    void aRunTakesEveryCaseOfItsDatasetByExternalIdWithoutFilters() {
        UUID dataset = filterCases();
        mapper.insertIfAbsent(sample(dataset("release-b"), "Q-0").build());

        assertThat(externalIds(mapper.listForRun(dataset, null, null, null)))
                .containsExactly("Q-1", "Q-2", "Q-3", "Q-4");
    }

    @Test
    void aRunTakesTheCasesOfTheGivenQuestionTypes() {
        UUID dataset = filterCases();

        assertThat(externalIds(mapper.listForRun(dataset, List.of("MULTI_HOP", "TEMPORAL_VERSIONED"), null, null)))
                .containsExactly("Q-2", "Q-3", "Q-4");
    }

    @Test
    void aRunTakesTheCasesOfTheGivenSplits() {
        UUID dataset = filterCases();

        assertThat(externalIds(mapper.listForRun(dataset, null, List.of("TEST"), null)))
                .containsExactly("Q-3", "Q-4");
    }

    @Test
    void aRunTakesTheCasesOfTheGivenDifficulties() {
        UUID dataset = filterCases();

        assertThat(externalIds(mapper.listForRun(dataset, null, null, List.of(1, 3))))
                .containsExactly("Q-1", "Q-3");
    }

    @Test
    void aRunTakesOnlyTheCasesMatchingEveryFilter() {
        UUID dataset = filterCases();

        assertThat(externalIds(mapper.listForRun(dataset, List.of("MULTI_HOP"), List.of("DEV"), null)))
                .containsExactly("Q-2");
        assertThat(mapper.listForRun(dataset, List.of("SIMPLE_RETRIEVAL"), List.of("TEST"), null)).isEmpty();
    }

    /** Q-1 simple, dev, 1; Q-2 multi-hop, dev, 2; Q-3 multi-hop, test, 3; Q-4 temporal, test, 4; inserted out of order. */
    private UUID filterCases() {
        UUID dataset = dataset("release-a");
        mapper.insertIfAbsent(sample(dataset, "Q-4").questionType("TEMPORAL_VERSIONED").split("TEST").difficulty(4).build());
        mapper.insertIfAbsent(sample(dataset, "Q-2").questionType("MULTI_HOP").split("DEV").difficulty(2).build());
        mapper.insertIfAbsent(sample(dataset, "Q-1").questionType("SIMPLE_RETRIEVAL").split("DEV").difficulty(1).build());
        mapper.insertIfAbsent(sample(dataset, "Q-3").questionType("MULTI_HOP").split("TEST").difficulty(3).build());
        return dataset;
    }

    private static List<String> externalIds(List<EvalCaseEntity> cases) {
        return cases.stream().map(EvalCaseEntity::getExternalId).toList();
    }

    private UUID dataset(String releaseId) {
        EvalDatasetEntity dataset = EvalDatasetMapperTest.benchmark(releaseId);
        datasets.insert(dataset);
        return dataset.getId();
    }

    private static EvalCaseEntity.EvalCaseEntityBuilder sample(UUID dataset, String externalId) {
        return EvalCaseEntity.builder()
                .datasetId(dataset).externalId(externalId).question("How many bikes?")
                .questionType("SIMPLE_RETRIEVAL").difficulty(1).split("DEV")
                .asOf(OffsetDateTime.of(2026, 4, 15, 9, 30, 0, 0, ZoneOffset.UTC)).apiVersionContext("v2")
                .referenceAnswer("Two.").requiredAssertions("[{\"assertionId\": \"A-1\", \"text\": \"two bikes\"}]")
                .negativeAssertions("[]").expectedEvidence("{\"documents\": [], \"records\": []}")
                .requiredTools("[]").expectedHops("[]").forbiddenShortcuts("[]")
                .conversation("{\"mode\": \"progressive_disclosure\"}").alignmentStatus("ALIGNED")
                .source("BENCHMARK").sourceRecord("{\"question_id\": \"" + externalId + "\"}");
    }


    // Scenario: Filtering by split and type (the case list reuses a run's filters)
    @Test
    void theCaseListFiltersAsARunDoesAndCountsTheEvidence() {
        UUID dataset = filterCases();
        jdbcTemplate.update("""
                UPDATE eval_case SET expected_evidence = '{"documents": [
                    {"evidenceId": "E-1", "docId": "D-1", "section": "A", "chunkId": "%s", "reason": null},
                    {"evidenceId": "E-2", "docId": "D-1", "section": "B", "chunkId": null,
                     "reason": "NO_CHUNK_WITH_HEADING"}], "records": ["sql:x"]}'::jsonb
                WHERE dataset_id = ? AND external_id = 'Q-2'""".formatted(UUID.randomUUID()), dataset);

        assertThat(mapper.listSummaries(dataset, List.of("MULTI_HOP"), List.of("DEV"), null))
                .singleElement().satisfies(row -> {
                    assertThat(row.getExternalId()).isEqualTo("Q-2");
                    assertThat(row.getDocumentEvidence()).isEqualTo(2);
                    assertThat(row.getAlignedEvidence()).isEqualTo(1);
                    assertThat(row.getSource()).isEqualTo("BENCHMARK");
                });
        assertThat(mapper.listSummaries(dataset, null, null, null)).extracting(EvalCaseSummaryEntity::getExternalId)
                .containsExactly("Q-1", "Q-2", "Q-3", "Q-4");
        assertThat(mapper.listSummaries(dataset, null, List.of("TEST"), List.of(4)))
                .extracting(EvalCaseSummaryEntity::getExternalId).containsExactly("Q-4");
        assertThat(mapper.listSummaries(dataset, null, null, null).get(0).getDocumentEvidence()).isZero();
    }

    @Test
    void aCaseIsReadByItsId() {
        UUID dataset = filterCases();
        UUID id = mapper.listByDatasetId(dataset).get(0).getId();

        assertThat(mapper.selectById(id).getExternalId()).isEqualTo("Q-1");
        assertThat(mapper.selectById(UUID.randomUUID())).isNull();
    }
}
