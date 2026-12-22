package com.thinkxecai.mapper;

import com.thinkxecai.model.entity.EvalCaseResultEntity;
import com.thinkxecai.model.entity.EvalCaseResultRowEntity;
import com.thinkxecai.model.entity.EvalResultEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

class EvalResultMapperTest extends MapperTestSupport {

    private static final String METRICS = "{\"3\": {\"mrr\": 0.5, \"ndcg\": 0.3869, \"recall\": 0.5, \"precision\": 0.3333}}";

    private static final UUID RETRIEVED = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID RELEVANT = UUID.fromString("00000000-0000-0000-0000-00000000000b");

    @Autowired
    private EvalResultMapper mapper;

    private UUID dataset;
    private UUID run;

    @BeforeEach
    void run() {
        jdbcTemplate.update("DELETE FROM eval_run");
        dataset = EvalRunMapperTest.insertDataset(jdbcTemplate, "release-a");
        run = jdbcTemplate.queryForObject("""
                INSERT INTO eval_run (dataset_id, strategies, k_values, filters, status, cases_total)
                VALUES (?, '["naive"]', '[3]', '{}', 'RUNNING', 3) RETURNING id""", UUID.class, dataset);
    }

    @Test
    void resultsAreReadWithTheirCasesByStrategyThenExternalId() {
        UUID second = insertCase("Q-2", "MULTI_HOP");
        UUID first = insertCase("Q-1", "SIMPLE_RETRIEVAL");
        mapper.insert(result(second, "naive", METRICS));
        mapper.insert(result(first, "naive", null));
        mapper.insert(result(first, "bm25", METRICS));

        assertThat(mapper.listByRunId(run))
                .extracting(EvalCaseResultEntity::getStrategy, EvalCaseResultEntity::getExternalId,
                        EvalCaseResultEntity::getQuestionType, EvalCaseResultEntity::getCaseId)
                .containsExactly(
                        tuple("bm25", "Q-1", "SIMPLE_RETRIEVAL", first),
                        tuple("naive", "Q-1", "SIMPLE_RETRIEVAL", first),
                        tuple("naive", "Q-2", "MULTI_HOP", second));
        EvalCaseResultEntity measured = mapper.listByRunId(run).get(2);
        assertThat(measured.getMetrics()).isEqualTo(METRICS);
        assertThat(measured.getRetrieved()).isEqualTo("[\"" + RETRIEVED + "\"]");
        assertThat(measured.getRelevant()).isEqualTo("[\"" + RELEVANT + "\"]");
        assertThat(mapper.listByRunId(run).get(1).getMetrics()).isNull();
    }

    @Test
    void aCaseHasOneResultPerStrategyInARun() {
        UUID kase = insertCase("Q-1", "SIMPLE_RETRIEVAL");
        mapper.insert(result(kase, "naive", METRICS));

        assertThatThrownBy(() -> mapper.insert(result(kase, "naive", null)))
                .isInstanceOf(DuplicateKeyException.class);
    }

    // Scenario: Three repeats of two cases (each repeat is its own row, ADR 100)
    @Test
    void eachRepeatOfACaseIsItsOwnResultReadInOrder() {
        UUID kase = insertCase("Q-1", "SIMPLE_RETRIEVAL");
        EvalResultEntity second = result(kase, "naive", METRICS);
        second.setRepeat(2);
        mapper.insert(second);
        mapper.insert(result(kase, "naive", null));

        assertThat(mapper.listByRunId(run)).extracting(EvalCaseResultEntity::getRepeat).containsExactly(1, 2);
        assertThat(mapper.listCaseResults(run, "naive")).extracting(EvalCaseResultRowEntity::getRepeat)
                .containsExactly(1, 2);
        assertThatThrownBy(() -> mapper.insert(second)).isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void aDeletedCaseTakesItsResults() {
        UUID kept = insertCase("Q-1", "SIMPLE_RETRIEVAL");
        UUID deleted = insertCase("Q-2", "SIMPLE_RETRIEVAL");
        mapper.insert(result(kept, "naive", METRICS));
        mapper.insert(result(deleted, "naive", METRICS));

        jdbcTemplate.update("DELETE FROM eval_case WHERE id = ?", deleted);

        assertThat(mapper.listByRunId(run)).extracting(EvalCaseResultEntity::getCaseId).containsExactly(kept);
    }

    @Test
    void aDeletedDatasetTakesItsRunsAndTheirResults() {
        mapper.insert(result(insertCase("Q-1", "SIMPLE_RETRIEVAL"), "naive", METRICS));

        jdbcTemplate.update("DELETE FROM eval_dataset WHERE id = ?", dataset);

        assertThat(countRows("eval_run", "id = ?", run)).isZero();
        assertThat(countRows("eval_result", "run_id = ?", run)).isZero();
    }

    private EvalResultEntity result(UUID kase, String strategy, String metrics) {
        return EvalResultEntity.builder()
                .runId(run).caseId(kase).strategy(strategy)
                .retrieved("[\"" + RETRIEVED + "\"]").relevant("[\"" + RELEVANT + "\"]").metrics(metrics)
                .build();
    }

    private UUID insertCase(String externalId, String questionType) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO eval_case (dataset_id, external_id, question, question_type, difficulty, split,
                                       alignment_status, source)
                VALUES (?, ?, 'How many bikes?', ?, 1, 'DEV', 'ALIGNED', 'BENCHMARK') RETURNING id""",
                UUID.class, dataset, externalId, questionType);
    }
}
