package com.thinkxecai.mapper;

import com.thinkxecai.model.entity.BenchmarkImportEntity;
import com.thinkxecai.model.entity.EvalDatasetEntity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BenchmarkImportMapperTest extends MapperTestSupport {

    @Autowired
    private BenchmarkImportMapper mapper;

    @Autowired
    private EvalDatasetMapper datasets;

    @Test
    void anImportStartsRunning() {
        BenchmarkImportEntity started = running("release-a");

        BenchmarkImportEntity read = mapper.selectById(started.getId());
        assertThat(read.getStatus()).isEqualTo("RUNNING");
        assertThat(read.getReleaseId()).isEqualTo("release-a");
        assertThat(read.getStartedAt()).isNotNull();
        assertThat(read.getFinishedAt()).isNull();
        assertThat(mapper.listRunning()).extracting(BenchmarkImportEntity::getId).containsExactly(started.getId());
    }

    @Test
    void aSecondRunningImportIsRefused() {
        running("release-a");

        assertThatThrownBy(() -> running("release-b")).isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void aCompletedImportKeepsItsReportAndIsFinishedOnce() {
        BenchmarkImportEntity started = running("release-a");

        assertThat(mapper.complete(started.getId(), "{\"cases\": 8}")).isEqualTo(1);
        assertThat(mapper.fail(started.getId(), "late")).isZero();

        BenchmarkImportEntity read = mapper.selectById(started.getId());
        assertThat(read.getStatus()).isEqualTo("COMPLETED");
        assertThat(read.getReport()).isEqualTo("{\"cases\": 8}");
        assertThat(read.getReason()).isNull();
        assertThat(read.getFinishedAt()).isNotNull();
        assertThat(mapper.listRunning()).isEmpty();
    }

    @Test
    void aFailedImportKeepsItsReasonAndAnotherMayStart() {
        BenchmarkImportEntity started = running("release-a");

        assertThat(mapper.fail(started.getId(), "embedding failed")).isEqualTo(1);

        BenchmarkImportEntity read = mapper.selectById(started.getId());
        assertThat(read.getStatus()).isEqualTo("FAILED");
        assertThat(read.getReason()).isEqualTo("embedding failed");
        assertThat(read.getFinishedAt()).isNotNull();
        assertThat(running("release-a").getId()).isNotEqualTo(started.getId());
    }

    @Test
    void theDatasetIsSetWhenItExists() {
        BenchmarkImportEntity started = running("release-a");
        EvalDatasetEntity dataset = EvalDatasetMapperTest.benchmark("release-a");
        datasets.insert(dataset);

        mapper.updateDataset(started.getId(), dataset.getId());

        assertThat(mapper.selectById(started.getId()).getDatasetId()).isEqualTo(dataset.getId());
    }

    private BenchmarkImportEntity running(String releaseId) {
        BenchmarkImportEntity entity = BenchmarkImportEntity.builder().releaseId(releaseId).build();
        mapper.insertRunning(entity);
        return entity;
    }


    // Scenario: A completed import is listed with its report (latest first)
    @Test
    void importsAreListedLatestFirst() {
        BenchmarkImportEntity first = running("release-a");
        mapper.complete(first.getId(), "{}");
        BenchmarkImportEntity second = running("release-b");
        jdbcTemplate.update("UPDATE benchmark_import SET started_at = now() - interval '1 hour' WHERE id = ?",
                first.getId());

        assertThat(mapper.listAll()).extracting(BenchmarkImportEntity::getId)
                .filteredOn(id -> id.equals(first.getId()) || id.equals(second.getId()))
                .containsExactly(second.getId(), first.getId());
    }
}
