package com.thinkxecai.mapper;

import com.thinkxecai.model.entity.EvalRunEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EvalRunMapperTest extends MapperTestSupport {

    static final String FILTERS = "{\"splits\": [\"DEV\"], \"difficulties\": null, \"questionTypes\": null}";
    private static final UUID AGENT = UUID.randomUUID();

    @Autowired
    private EvalRunMapper mapper;

    private UUID dataset;

    @BeforeEach
    void dataset() {
        // Runs recorded by an earlier, interrupted backend would block the inserts below; this test's transaction
        // rolls the change back.
        jdbcTemplate.update("DELETE FROM eval_run");
        dataset = insertDataset(jdbcTemplate, "release-a");
    }

    @Test
    void aRunStartsRunningWithWhatItMeasures() {
        EvalRunEntity started = running();

        EvalRunEntity read = mapper.selectById(started.getId());
        assertThat(read.getStatus()).isEqualTo("RUNNING");
        assertThat(read.getDatasetId()).isEqualTo(dataset);
        assertThat(read.getReleaseId()).isEqualTo("release-a");
        assertThat(read.getManifestSha256()).isEqualTo("sha-release-a");
        assertThat(read.getKind()).isEqualTo("AGENT");
        assertThat(read.getAgentId()).isEqualTo(AGENT);
        assertThat(read.getAgent()).isEqualTo("{\"name\": \"Support\"}");
        assertThat(read.getRepeats()).isEqualTo(3);
        assertThat(read.getStrategies()).isEqualTo("[\"naive\"]");
        assertThat(read.getStrategySettings()).isEqualTo("{\"naive\": {\"depth\": 7}}");
        assertThat(read.getKValues()).isEqualTo("[3, 5]");
        assertThat(read.getFilters()).isEqualTo(FILTERS);
        assertThat(read.getEmbeddingIdentity()).isNull();
        assertThat(read.getKbChunkCounts()).isNull();
        assertThat(read.getCasesTotal()).isEqualTo(2);
        assertThat(read.getCasesDone()).isZero();
        assertThat(read.getStartedAt()).isNotNull();
        assertThat(read.getFinishedAt()).isNull();
        assertThat(mapper.listRunning()).extracting(EvalRunEntity::getId).containsExactly(started.getId());
    }

    @Test
    void aSecondRunningRunIsRefused() {
        running();

        assertThatThrownBy(this::running).isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void theInputsAndEachFinishedCaseAreRecorded() {
        EvalRunEntity started = running();

        mapper.recordInputs(started.getId(), "{\"model\": \"bge-m3\"}",
                "[{\"kbId\": \"k\", \"kbName\": \"a\", \"chunks\": 4}]");
        assertThat(mapper.countCaseDone(started.getId())).isEqualTo(1);
        assertThat(mapper.countCaseDone(started.getId())).isEqualTo(1);

        EvalRunEntity read = mapper.selectById(started.getId());
        assertThat(read.getEmbeddingIdentity()).isEqualTo("{\"model\": \"bge-m3\"}");
        assertThat(read.getKbChunkCounts()).isEqualTo("[{\"kbId\": \"k\", \"chunks\": 4, \"kbName\": \"a\"}]");
        assertThat(read.getCasesDone()).isEqualTo(2);
    }

    @Test
    void moreFinishedCasesThanChosenAreRefused() {
        EvalRunEntity started = running();
        mapper.countCaseDone(started.getId());
        mapper.countCaseDone(started.getId());

        assertThatThrownBy(() -> mapper.countCaseDone(started.getId()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void aCompletedRunIsFinishedOnceAndCountsNoMoreCases() {
        EvalRunEntity started = running();

        assertThat(mapper.complete(started.getId())).isEqualTo(1);
        assertThat(mapper.fail(started.getId(), "late")).isZero();
        assertThat(mapper.stop(started.getId())).isZero();
        assertThat(mapper.countCaseDone(started.getId())).isZero();
        assertThat(mapper.recordInputs(started.getId(), "{}", "[]")).isZero();

        EvalRunEntity read = mapper.selectById(started.getId());
        assertThat(read.getStatus()).isEqualTo("COMPLETED");
        assertThat(read.getReason()).isNull();
        assertThat(read.getCasesDone()).isZero();
        assertThat(read.getFinishedAt()).isNotNull();
        assertThat(mapper.listRunning()).isEmpty();
    }

    @Test
    void aFailedRunKeepsItsReasonAndAnotherMayStart() {
        EvalRunEntity started = running();

        assertThat(mapper.fail(started.getId(), "Case Q-1: embedding failed")).isEqualTo(1);

        EvalRunEntity read = mapper.selectById(started.getId());
        assertThat(read.getStatus()).isEqualTo("FAILED");
        assertThat(read.getReason()).isEqualTo("Case Q-1: embedding failed");
        assertThat(read.getFinishedAt()).isNotNull();
        assertThat(running().getId()).isNotEqualTo(started.getId());
    }

    @Test
    void aStoppedRunIsFinished() {
        EvalRunEntity started = running();

        assertThat(mapper.stop(started.getId())).isEqualTo(1);
        assertThat(mapper.complete(started.getId())).isZero();

        EvalRunEntity read = mapper.selectById(started.getId());
        assertThat(read.getStatus()).isEqualTo("STOPPED");
        assertThat(read.getFinishedAt()).isNotNull();
    }

    @Test
    void aFinishedRunNeedsItsFinishTime() {
        EvalRunEntity started = running();

        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE eval_run SET status = 'COMPLETED' WHERE id = ?", started.getId()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void aRunningRunHasNoFinishTime() {
        EvalRunEntity started = running();

        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE eval_run SET finished_at = now() WHERE id = ?", started.getId()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void aRunGoesWithItsDataset() {
        EvalRunEntity started = running();

        jdbcTemplate.update("DELETE FROM eval_dataset WHERE id = ?", dataset);

        assertThat(mapper.selectById(started.getId())).isNull();
    }

    private EvalRunEntity running() {
        EvalRunEntity entity = EvalRunEntity.builder()
                .datasetId(dataset).releaseId("release-a").manifestSha256("sha-release-a")
                .kind("AGENT").agentId(AGENT).agent("{\"name\": \"Support\"}").repeats(3)
                .strategies("[\"naive\"]").strategySettings("{\"naive\": {\"depth\": 7}}")
                .kValues("[3, 5]").filters(FILTERS).casesTotal(2)
                .build();
        mapper.insertRunning(entity);
        return entity;
    }

    static UUID insertDataset(JdbcTemplate jdbc, String releaseId) {
        return jdbc.queryForObject("""
                INSERT INTO eval_dataset (name, source, release_id, manifest_sha256)
                VALUES (?, 'BENCHMARK', ?, ?) RETURNING id""", UUID.class, releaseId, releaseId, "sha-" + releaseId);
    }


    // Scenario: Two runs of one dataset (latest first, and only that dataset's)
    @Test
    void runsAreListedLatestFirstByDataset() {
        EvalRunEntity first = running();
        mapper.stop(first.getId());
        EvalRunEntity second = running();
        jdbcTemplate.update("UPDATE eval_run SET started_at = now() - interval '1 hour' WHERE id = ?", first.getId());
        UUID other = insertDataset(jdbcTemplate, "release-b");

        assertThat(mapper.list(dataset)).extracting(EvalRunEntity::getId)
                .containsExactly(second.getId(), first.getId());
        assertThat(mapper.list(other)).isEmpty();
        assertThat(mapper.list(null)).extracting(EvalRunEntity::getId).contains(first.getId(), second.getId());
    }
}
