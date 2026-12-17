package com.thinkxecai.service;

import com.thinkxecai.benchmark.BenchmarkFixture;
import com.thinkxecai.config.FixedEmbeddingIdentityConfig;
import com.thinkxecai.db.OwnDatabase;
import com.thinkxecai.model.CaseSplit;
import com.thinkxecai.model.QuestionType;
import com.thinkxecai.model.request.StartEvalRunRequest;
import com.thinkxecai.model.vo.BenchmarkImportVO;
import com.thinkxecai.model.vo.EvalCaseResultsVO;
import com.thinkxecai.model.vo.EvalCaseSummaryVO;
import com.thinkxecai.model.vo.EvalRunReportVO;
import com.thinkxecai.model.vo.EvalRunReportVO.KReportVO;
import com.thinkxecai.model.vo.EvalRunReportVO.MeansVO;
import com.thinkxecai.model.vo.EvalRunReportVO.QuestionTypeMeansVO;
import com.thinkxecai.model.vo.EvalRunVO;
import com.thinkxecai.model.vo.KbChunkCountVO;
import com.thinkxecai.rag.embedding.EmbeddingIdentity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * Retrieval evaluation end to end (spec evaluation, ADR 079): the project's fixture release is imported, then a run
 * with strategy {@code naive} and k values 3 and 5 completes, and its report is read. The embedding model is
 * stubbed with a bag-of-words vector, so a question lands near the sections that share its words. Imports and runs
 * commit on their own threads, so this test removes what it created.
 */
@ContextConfiguration(initializers = OwnDatabase.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class EvalEndToEndTest extends ServiceTestSupport {

    private static final Path RELEASE = createDirectory("thinkxecai-eval-e2e-").resolve("release");
    private static final Path STORAGE = createDirectory("thinkxecai-eval-e2e-storage-");

    @Autowired
    private BenchmarkImportFacadeService imports;

    @Autowired
    private EvalRunFacadeService runs;

    @Autowired
    private EvalReportService reports;

    @Autowired
    private EvalDatasetFacadeService datasets;

    @Autowired
    private EvalResultService results;

    @MockitoBean
    private EmbeddingModel embeddingModel;

    @DynamicPropertySource
    static void useTheFixtureCopy(DynamicPropertyRegistry registry) {
        registry.add("thinkxecai.benchmark.dataset-path", RELEASE::toString);
        registry.add("thinkxecai.document.storage-path", STORAGE::toString);
    }

    @BeforeEach
    void fixtureAndEmbeddings() {
        if (!Files.isDirectory(RELEASE)) {
            BenchmarkFixture.copyTo(RELEASE);
        }
        when(embeddingModel.embed(anyList())).thenAnswer(invocation -> {
            List<float[]> vectors = new ArrayList<>();
            for (Object text : invocation.<List<?>>getArgument(0)) {
                vectors.add(words(text.toString()));
            }
            return vectors;
        });
        when(embeddingModel.embed(anyString())).thenAnswer(invocation -> words(invocation.getArgument(0)));
    }

    @AfterEach
    void removeWhatTheTestCreated() {
        await(() -> count("benchmark_import", "status = 'RUNNING'") + count("eval_run", "status = 'RUNNING'") == 0);
        jdbcTemplate.update("DELETE FROM knowledge_base WHERE name LIKE 'fixture-%'");
        jdbcTemplate.update("DELETE FROM eval_dataset WHERE release_id LIKE 'fixture-%'");
        jdbcTemplate.update("DELETE FROM benchmark_import WHERE release_id LIKE 'fixture-%'");
        OwnDatabase.clearRecords(jdbcTemplate);
    }

    // Scenarios: A run starts in the background; A completed run says what it measured; The report by question type;
    // Filters by split and type
    @Test
    void theFixtureIsImportedRunAndReported() {
        BenchmarkImportVO imported = imports.startImport();
        await(() -> imports.getImport(UUID.fromString(imported.getId())).getStatus() != BenchmarkImportVO.Status.RUNNING);
        BenchmarkImportVO done = imports.getImport(UUID.fromString(imported.getId()));
        assertThat(done.getStatus()).isEqualTo(BenchmarkImportVO.Status.COMPLETED);
        UUID dataset = UUID.fromString(done.getDatasetId());
        int cases = count("eval_case", "dataset_id = ?", dataset);
        int measurable = count("eval_case", "dataset_id = ? AND jsonb_path_exists(expected_evidence, "
                + "'$.documents[*] ? (@.chunkId != null)')", dataset);

        // Scenarios: The imported fixture is listed; A completed import is listed with its report
        assertThat(datasets.listDatasets()).filteredOn(d -> d.id().equals(dataset.toString())).singleElement()
                .satisfies(listed -> {
                    assertThat(listed.releaseId()).isEqualTo(BenchmarkFixture.RELEASE_ID);
                    assertThat(listed.knowledgeBases()).hasSize(5);
                    assertThat(listed.cases()).isEqualTo(8);
                    assertThat(listed.alignedCases() + listed.partialCases()).isEqualTo(8);
                });
        assertThat(imports.listImports().get(0)).satisfies(latest -> {
            assertThat(latest.getId()).isEqualTo(imported.getId());
            assertThat(latest.getStatus()).isEqualTo(BenchmarkImportVO.Status.COMPLETED);
            assertThat(latest.getReport()).isNotNull();
        });

        EvalRunVO started = runs.startRun(StartEvalRunRequest.builder()
                .datasetId(dataset).strategies(List.of("naive")).kValues(List.of(5, 3)).build());
        assertThat(started.getStatus()).isEqualTo(EvalRunVO.Status.RUNNING);
        UUID runId = UUID.fromString(started.getId());
        await(() -> runs.getRun(runId).getStatus() != EvalRunVO.Status.RUNNING);

        EvalRunVO run = runs.getRun(runId);
        assertThat(run.getStatus()).isEqualTo(EvalRunVO.Status.COMPLETED);
        assertThat(run.getReleaseId()).isEqualTo(BenchmarkFixture.RELEASE_ID);
        assertThat(run.getManifestSha256()).isEqualTo(jdbcTemplate.queryForObject(
                "SELECT manifest_sha256 FROM eval_dataset WHERE id = ?", String.class, dataset));
        assertThat(run.getKValues()).containsExactly(3, 5);
        assertThat(run.getEmbeddingIdentity()).isEqualTo(FixedEmbeddingIdentityConfig.TEST_IDENTITY);
        assertThat(run.getKnowledgeBases()).hasSize(5).allSatisfy(kb -> assertThat(kb.chunks()).isPositive());
        assertThat(run.getKnowledgeBases().stream().mapToInt(KbChunkCountVO::chunks).sum()).isEqualTo(count(
                "chunk_bge_m3 c JOIN eval_dataset_kb k ON k.kb_id = c.kb_id", "k.dataset_id = ?", dataset));
        assertThat(run.getCasesTotal()).isEqualTo(cases).isEqualTo(8);
        assertThat(run.getCasesDone()).isEqualTo(cases);

        EvalRunReportVO report = reports.getReport(runId);
        assertThat(report.status()).isEqualTo(EvalRunVO.Status.COMPLETED);
        assertThat(report.strategies()).singleElement().satisfies(naive -> {
            assertThat(naive.strategy()).isEqualTo("naive");
            assertThat(naive.byK()).extracting(KReportVO::k).containsExactly(3, 5);
            for (KReportVO atK : naive.byK()) {
                MeansVO overall = atK.overall();
                assertThat(overall.measured()).isEqualTo(measurable);
                assertThat(overall.measured() + overall.notMeasured()).isEqualTo(cases);
                assertThat(overall.metrics()).containsOnlyKeys("recall", "precision", "mrr", "ndcg")
                        .allSatisfy((name, mean) -> assertThat(mean).as(name).isBetween(0.0, 1.0));
                assertThat(atK.byQuestionType().stream().mapToInt(type -> type.measured() + type.notMeasured()).sum())
                        .isEqualTo(cases);
                assertThat(atK.byQuestionType()).extracting(QuestionTypeMeansVO::questionType)
                        .containsExactlyElementsOf(questionTypesWithCases(dataset));
            }
        });

        // Per-case results of the fixture run, at each k: one row per case, as many measured as the report says,
        // and at most k ranked sections each.
        for (int k : List.of(3, 5)) {
            EvalCaseResultsVO perCase = results.getCaseResults(runId, "naive", k, false);
            assertThat(perCase.cases()).hasSize(cases);
            assertThat(perCase.cases()).filteredOn(EvalCaseResultsVO.CaseResultVO::measured).hasSize(measurable);
            assertThat(perCase.cases()).allSatisfy(row -> assertThat(row.ranked()).hasSizeLessThanOrEqualTo(k));
        }

        // Scenario: Filters by split and type, on the fixture
        EvalRunVO filtered = runs.startRun(StartEvalRunRequest.builder()
                .datasetId(dataset).strategies(List.of("naive")).kValues(List.of(3))
                .splits(List.of(CaseSplit.DEV)).questionTypes(List.of(QuestionType.MULTI_HOP)).build());
        UUID filteredId = UUID.fromString(filtered.getId());
        await(() -> runs.getRun(filteredId).getStatus() != EvalRunVO.Status.RUNNING);
        List<String> devMultiHop = jdbcTemplate.queryForList("SELECT external_id FROM eval_case WHERE dataset_id = ? "
                + "AND split = 'DEV' AND question_type = 'MULTI_HOP' ORDER BY external_id", String.class, dataset);
        assertThat(devMultiHop).hasSize(1);
        assertThat(runs.getRun(filteredId).getStatus()).isEqualTo(EvalRunVO.Status.COMPLETED);
        assertThat(jdbcTemplate.queryForList("SELECT c.external_id FROM eval_result r JOIN eval_case c "
                + "ON c.id = r.case_id WHERE r.run_id = ? ORDER BY c.external_id", String.class, filteredId))
                .isEqualTo(devMultiHop);

        // Scenarios: Filtering by split and type, on the fixture's case list; Two runs of one dataset
        assertThat(datasets.listCases(dataset, List.of(QuestionType.MULTI_HOP), List.of(CaseSplit.DEV), null))
                .extracting(EvalCaseSummaryVO::externalId).isEqualTo(devMultiHop);
        assertThat(runs.listRuns(dataset)).extracting(EvalRunVO::getId)
                .containsExactly(filtered.getId(), started.getId());
    }

    private List<QuestionType> questionTypesWithCases(UUID dataset) {
        List<String> stored = jdbcTemplate.queryForList(
                "SELECT DISTINCT question_type FROM eval_case WHERE dataset_id = ?", String.class, dataset);
        return List.of(QuestionType.values()).stream().filter(type -> stored.contains(type.name())).toList();
    }

    /** Each word adds 1 at a dimension chosen by its hash; the vector is then made unit length. */
    private static float[] words(String text) {
        float[] vector = new float[EmbeddingIdentity.DIMENSIONS];
        for (String word : text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            if (!word.isEmpty()) {
                vector[Math.floorMod(word.hashCode(), vector.length)] += 1f;
            }
        }
        double norm = 0;
        for (float value : vector) {
            norm += value * value;
        }
        if (norm == 0) {
            vector[0] = 1f;
            return vector;
        }
        for (int i = 0; i < vector.length; i++) {
            vector[i] /= (float) Math.sqrt(norm);
        }
        return vector;
    }

    private int count(String table, String where, Object... args) {
        return countRows(table, where, args);
    }

    private static void await(Supplier<Boolean> condition) {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(60));
        while (!condition.get() && Instant.now().isBefore(deadline)) {
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
    }

    private static Path createDirectory(String prefix) {
        try {
            return Files.createTempDirectory(prefix);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
