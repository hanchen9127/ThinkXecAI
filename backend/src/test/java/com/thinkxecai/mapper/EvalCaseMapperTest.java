package com.thinkxecai.mapper;

import com.thinkxecai.model.entity.EvalCaseEntity;
import com.thinkxecai.model.entity.EvalDatasetEntity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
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
}
