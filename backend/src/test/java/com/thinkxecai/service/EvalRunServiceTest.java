package com.thinkxecai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.agent.model.ChatClientRegistry;
import com.thinkxecai.benchmark.BenchmarkFixture;
import com.thinkxecai.config.FixedEmbeddingIdentityConfig;
import com.thinkxecai.exception.BizException;
import com.thinkxecai.mapper.ChunkMapper;
import com.thinkxecai.model.CaseSplit;
import com.thinkxecai.model.QuestionType;
import com.thinkxecai.model.entity.ChunkEntity;
import com.thinkxecai.model.request.StartEvalRunRequest;
import com.thinkxecai.model.request.UpdateAgentRequest;
import com.thinkxecai.model.request.UpdateKnowledgeBaseRequest;
import com.thinkxecai.model.vo.EvalRunAgentVO;
import com.thinkxecai.model.vo.EvalRunFiltersVO;
import com.thinkxecai.model.vo.EvalRunReportVO;
import com.thinkxecai.model.vo.EvalRunVO;
import com.thinkxecai.model.vo.EvalRunVO.Status;
import com.thinkxecai.model.vo.KbChunkCountVO;
import com.thinkxecai.rag.embedding.EmbeddingIdentity;
import com.thinkxecai.rag.embedding.EmbeddingInput;
import com.thinkxecai.service.impl.BackgroundWork;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.ResourceAccessException;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * Retrieval-only evaluation runs (spec evaluation, ADR 079) over a small dataset built here: knowledge base A holds
 * three sections of one document, knowledge base B one section, and the embedding model maps each question to a
 * chosen vector, so every ranking is known in advance:
 * <ul>
 *   <li>Q-1 (simple, dev, 1): evidence A1; B1 is nearer, so the ranking starts B1, A1.</li>
 *   <li>Q-2 (multi-hop, dev, 2): evidence A2, aligned, and one piece that did not align; A2 is ranked 1.</li>
 *   <li>Q-3 (multi-hop, test, 3): evidence A1; A3, another section of A1's document, is ranked 1 and B1 2.</li>
 *   <li>Q-4 (temporal, test, 4): record evidence only.</li>
 * </ul>
 * Runs commit on their own thread, so these tests are not rolled back: they remove what they created.
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class EvalRunServiceTest extends ServiceTestSupport {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Path RELEASE = createDirectory().resolve("release");
    private static final String PREFIX = "evalrun-";

    @Autowired
    private EvalRunFacadeService service;

    @Autowired
    private AgentFacadeService agents;

    @Autowired
    private KnowledgeBaseFacadeService knowledgeBases;

    @Autowired
    private BenchmarkImportFacadeService imports;

    @Autowired
    private EvalReportService reports;

    @Autowired
    private BackgroundWork work;

    @Autowired
    private ChunkMapper chunkMapper;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Value("${thinkxecai.rag.hybrid.candidates}")
    private int candidates;

    @Value("${thinkxecai.rag.hybrid.rerank-candidates}")
    private int rerankCandidates;

    @Value("${thinkxecai.rag.agentic.max-model-calls}")
    private int maxModelCalls;

    @Value("${thinkxecai.rag.agentic.max-tool-calls}")
    private int maxToolCalls;

    /** Without a client: an Agentic case ends FAILED, and no model service is called. */
    @MockitoBean
    private ChatClientRegistry chatClientRegistry;

    @MockitoBean
    private EmbeddingModel embeddingModel;

    private final Map<String, float[]> queries = new HashMap<>();
    private final AtomicInteger embeddings = new AtomicInteger();
    /** Held closed, every query embedding waits, so the run stays RUNNING. */
    private volatile CountDownLatch gate = new CountDownLatch(0);
    /** Counted down when a query embedding starts. */
    private volatile CountDownLatch embedding = new CountDownLatch(1);

    private UUID dataset;
    private UUID kbA;
    private UUID kbB;
    private UUID a1;
    private UUID a2;
    private UUID a3;
    private UUID b1;

    @DynamicPropertySource
    static void useTheFixtureCopy(DynamicPropertyRegistry registry) {
        registry.add("thinkxecai.benchmark.dataset-path", RELEASE::toString);
    }

    @BeforeEach
    void datasetAndQueries() {
        if (!Files.isDirectory(RELEASE)) {
            BenchmarkFixture.copyTo(RELEASE);
        }
        dataset = jdbcTemplate.queryForObject("""
                INSERT INTO eval_dataset (name, source, release_id, manifest_sha256)
                VALUES ('evalrun-release', 'BENCHMARK', 'evalrun-release', 'sha-evalrun') RETURNING id""", UUID.class);
        kbA = insertKnowledgeBase(PREFIX + "a");
        kbB = insertKnowledgeBase(PREFIX + "b");
        jdbcTemplate.update("INSERT INTO eval_dataset_kb (dataset_id, corpus, kb_id, tool_name) VALUES (?, 'a', ?, 'a'), "
                + "(?, 'b', ?, 'b')", dataset, kbA, dataset, kbB);
        UUID deposits = insertDocument(kbA, "deposits.md");
        a1 = insertChunk(kbA, deposits, "Deposit refunds", vector(0, 1f));
        a2 = insertChunk(kbA, deposits, "Holding period", vector(1, 1f));
        a3 = insertChunk(kbA, deposits, "Station fees", vector(2, 1f));
        b1 = insertChunk(kbB, insertDocument(kbB, "rules.md"), "Deposits", vector(3, 1f));

        insertCase("Q-1", QuestionType.SIMPLE_RETRIEVAL, CaseSplit.DEV, 1, evidence(a1), vector(3, 1f, 0, 0.9f));
        insertCase("Q-2", QuestionType.MULTI_HOP, CaseSplit.DEV, 2, evidence(a2, null), vector(1, 1f));
        insertCase("Q-3", QuestionType.MULTI_HOP, CaseSplit.TEST, 3, evidence(a1), vector(2, 1f, 3, 0.5f));
        insertCase("Q-4", QuestionType.TEMPORAL_VERSIONED, CaseSplit.TEST, 4,
                "{\"documents\": [], \"records\": [\"sql:rides#R-1\"]}", vector(0, 1f));

        when(embeddingModel.embed(anyString())).thenAnswer(invocation -> {
            embedding.countDown();
            gate.await(30, TimeUnit.SECONDS);
            embeddings.incrementAndGet();
            return queries.get(invocation.<String>getArgument(0));
        });
    }

    @AfterEach
    void removeWhatTheTestCreated() {
        gate.countDown();
        Instant deadline = Instant.now().plus(Duration.ofSeconds(60));
        while (count("eval_run", "status = 'RUNNING'") > 0 && Instant.now().isBefore(deadline)) {
            sleep();
        }
        jdbcTemplate.update("DELETE FROM eval_dataset WHERE release_id LIKE 'evalrun-%'");
        jdbcTemplate.update("DELETE FROM agent WHERE name LIKE 'evalrun-%'");
        jdbcTemplate.update("DELETE FROM knowledge_base WHERE name LIKE 'evalrun-%'");
    }

    // Scenarios: A run starts in the background; A completed run says what it measured
    @Test
    void aRunStartsInTheBackgroundAndSaysWhatItMeasured() {
        gate = new CountDownLatch(1);

        EvalRunVO started = service.startRun(request(List.of(1, 2)));

        assertThat(started.getStatus()).isEqualTo(Status.RUNNING);
        assertThat(started.getKind()).isEqualTo(EvalRunVO.Kind.RETRIEVAL);
        assertThat(started.getAgent()).isNull();
        assertThat(started.getCasesTotal()).isEqualTo(4);
        assertThat(started.getCasesDone()).isZero();
        assertThat(started.getFinishedAt()).isNull();
        gate.countDown();
        EvalRunVO done = awaitFinished(started);
        assertThat(done.getStatus()).isEqualTo(Status.COMPLETED);
        assertThat(done.getReason()).isNull();
        assertThat(done.getDatasetId()).isEqualTo(dataset.toString());
        assertThat(done.getReleaseId()).isEqualTo("evalrun-release");
        assertThat(done.getManifestSha256()).isEqualTo("sha-evalrun");
        assertThat(done.getStrategies()).containsExactly("naive");
        assertThat(done.getKValues()).containsExactly(1, 2);
        assertThat(done.getFilters()).isEqualTo(new EvalRunFiltersVO(null, null, null));
        assertThat(done.getEmbeddingIdentity()).isEqualTo(FixedEmbeddingIdentityConfig.TEST_IDENTITY);
        assertThat(done.getKnowledgeBases()).containsExactly(
                new KbChunkCountVO(kbA.toString(), PREFIX + "a", 3), new KbChunkCountVO(kbB.toString(), PREFIX + "b", 1));
        assertThat(done.getCasesDone()).isEqualTo(4);
        assertThat(done.getFinishedAt()).isNotNull();
    }

    // Scenario: A Hybrid run names its counts (the run fails at its first case if no re-ranker runs; its settings are
    // recorded before that)
    @Test
    void aRunRecordsItsStrategiesSettings() {
        StartEvalRunRequest request = request(List.of(1)).toBuilder().strategies(List.of("naive", "hybrid")).build();

        EvalRunVO started = service.startRun(request);

        Map<String, Map<String, Integer>> expected = Map.of("naive", Map.of(),
                "hybrid", Map.of("candidates", candidates, "rerankCandidates", rerankCandidates));
        assertThat(started.getStrategySettings()).isEqualTo(expected);
        assertThat(awaitFinished(started).getStrategySettings()).isEqualTo(expected);
    }

    // Scenario: A run from before settings were recorded (the migration itself: SchemaMigrationTest)
    @Test
    void aRunWithoutRecordedSettingsGivesNull() {
        UUID earlier = jdbcTemplate.queryForObject("""
                INSERT INTO eval_run (dataset_id, strategies, k_values, filters, status, cases_total, finished_at)
                VALUES (?, '["hybrid"]', '[1]', '{}', 'COMPLETED', 1, now()) RETURNING id""", UUID.class, dataset);

        assertThat(service.getRun(earlier).getStrategySettings()).isNull();
        assertThat(service.getRun(earlier).getStrategies()).containsExactly("hybrid");
    }

    // Scenario: Updated and deleted sections do not shift a run. The scores are compared, which decide the order:
    // whether two sections change places depends on what else is stored.
    @Test
    void aRunStartsFromAKeywordIndexWithoutUpdatedOrDeletedSections() {
        chunkMapper.rebuildKeywordIndex();
        Map<UUID, Float> clean = keywordScores();
        assertThat(clean).containsOnlyKeys(a1, a2, a3);

        jdbcTemplate.update("UPDATE chunk_bge_m3 SET embedding = embedding WHERE kb_id IN (?, ?)", kbA, kbB);
        // In one statement, so the deleted sections share a part of the index with one that is still stored then.
        jdbcTemplate.update("""
                INSERT INTO chunk_bge_m3 (kb_id, doc_id, title, content, embedding)
                SELECT kb_id, doc_id, 'added', 'other words', embedding
                FROM chunk_bge_m3, generate_series(0, 20) WHERE id = ?""", a1);
        jdbcTemplate.update("""
                DELETE FROM chunk_bge_m3 WHERE title = 'added' AND kb_id = ?
                AND id <> (SELECT id FROM chunk_bge_m3 WHERE title = 'added' AND kb_id = ? LIMIT 1)""", kbA, kbA);
        jdbcTemplate.update("DELETE FROM chunk_bge_m3 WHERE title = 'added' AND kb_id = ?", kbA);
        assertThat(keywordScores()).as("deleted sections still count").isNotEqualTo(clean);
        long file = keywordIndexFile();

        assertThat(awaitFinished(service.startRun(request(List.of(1)))).getStatus()).isEqualTo(Status.COMPLETED);

        assertThat(keywordScores()).isEqualTo(clean);
        // A vacuum often gives the same scores here, but not after every update (ADR 089). Only a rebuild writes a
        // new file.
        assertThat(keywordIndexFile()).as("the index was rebuilt").isNotEqualTo(file);
    }

    // Scenario: The index stays locked
    @Test
    void aRunThatCannotLockTheKeywordIndexInTimeFailsSayingSo() {
        EvalRunVO finished = jdbcTemplate.execute((ConnectionCallback<EvalRunVO>) reader -> {
            reader.setAutoCommit(false);
            try (Statement read = reader.createStatement()) {
                // Reading the sections locks their indexes until this transaction ends.
                read.execute("SELECT count(*) FROM chunk_bge_m3");
                return awaitFinished(service.startRun(request(List.of(1))));
            } finally {
                reader.rollback();
                reader.setAutoCommit(true);
            }
        });

        assertThat(finished.getStatus()).isEqualTo(Status.FAILED);
        assertThat(finished.getReason()).isEqualTo("Failed while rebuilding the keyword index: "
                + "another operation kept the data locked; try again");
        // The limit is 5 seconds; the rest is room for a slow machine.
        assertThat(finished.getFinishedAt()).isBefore(finished.getStartedAt().plusSeconds(15));
    }

    /** Left on the pooled connection, the limit would fail a later upload that waits for a lock. */
    @Test
    void theRebuildLeavesNoLockLimitOnItsConnection() {
        // One connection for both, without a transaction around them.
        TransactionTemplate oneConnection = new TransactionTemplate(transactionManager);
        oneConnection.setPropagationBehavior(TransactionDefinition.PROPAGATION_SUPPORTS);

        String limit = oneConnection.execute(status -> {
            chunkMapper.rebuildKeywordIndex();
            return jdbcTemplate.queryForObject("SHOW lock_timeout", String.class);
        });

        assertThat(limit).isEqualTo("0");
    }

    // Scenarios: Other knowledge bases compete; A partial case is measured on what aligned; Another section of the
    // evidence document is a miss; A case without document evidence is not measured
    @Test
    void eachCaseIsRankedOverEveryKnowledgeBaseAndMeasuredOnItsAlignedEvidence() {
        UUID run = UUID.fromString(awaitFinished(service.startRun(request(List.of(1, 2)))).getId());

        Map<String, Map<String, Object>> results = results(run);
        assertThat(results.keySet()).containsExactly("Q-1", "Q-2", "Q-3", "Q-4");
        // Q-1: B1 of the other knowledge base is nearer than the evidence.
        assertThat(ranked(results.get("Q-1"))).startsWith(b1, a1);
        assertThat(metric(results.get("Q-1"), 1, "recall")).isZero();
        assertThat(metric(results.get("Q-1"), 2, "recall")).isEqualTo(1.0);
        assertThat(metric(results.get("Q-1"), 2, "mrr")).isEqualTo(0.5);
        // Q-2: measured on its aligned piece only.
        assertThat(relevant(results.get("Q-2"))).containsExactly(a2.toString());
        assertThat(metric(results.get("Q-2"), 1, "recall")).isEqualTo(1.0);
        // Q-3: A3, of the evidence's own document, is ranked 1, and is a miss.
        assertThat(ranked(results.get("Q-3"))).startsWith(a3, b1);
        for (String name : List.of("recall", "mrr", "ndcg")) {
            assertThat(metric(results.get("Q-3"), 2, name)).as(name).isZero();
        }
        // Q-4: retrieved, not measured.
        assertThat(ranked(results.get("Q-4"))).hasSize(2);
        assertThat(relevant(results.get("Q-4"))).isEmpty();
        assertThat(results.get("Q-4").get("metrics")).isNull();
    }

    // Scenario: One run gives what two would
    @Test
    void oneRunWithSeveralKValuesGivesWhatARunWithOneGives() {
        UUID both = UUID.fromString(awaitFinished(service.startRun(request(List.of(3, 1)))).getId());
        UUID one = UUID.fromString(awaitFinished(service.startRun(request(List.of(1)))).getId());

        Map<String, Map<String, Object>> fromBoth = results(both);
        Map<String, Map<String, Object>> fromOne = results(one);
        for (String externalId : List.of("Q-1", "Q-2", "Q-3")) {
            assertThat(metrics(fromBoth.get(externalId)).get("1")).as(externalId)
                    .isEqualTo(metrics(fromOne.get(externalId)).get("1"));
        }
        assertThat(ranked(fromBoth.get("Q-1"))).hasSize(3);
        assertThat(ranked(fromOne.get("Q-1"))).hasSize(1);
        assertThat(service.getRun(both).getKValues()).containsExactly(1, 3);
    }

    // Scenario: The same run twice
    @Test
    void theSameRunTwiceGivesTheSameRankingsAndReport() {
        UUID first = UUID.fromString(awaitFinished(service.startRun(request(List.of(1, 2)))).getId());
        UUID second = UUID.fromString(awaitFinished(service.startRun(request(List.of(1, 2)))).getId());

        assertThat(results(second)).isEqualTo(results(first));
        assertThat(reports.getReport(second).strategies()).isEqualTo(reports.getReport(first).strategies());
    }

    // Scenario: A report does not change when the knowledge bases do
    @Test
    void aReportDoesNotChangeWhenTheKnowledgeBasesDo() {
        UUID run = UUID.fromString(awaitFinished(service.startRun(request(List.of(1, 2)))).getId());
        EvalRunReportVO before = reports.getReport(run);

        jdbcTemplate.update("DELETE FROM document WHERE kb_id = ?", kbA);

        assertThat(reports.getReport(run)).isEqualTo(before);
        assertThat(before.strategies().get(0).byK().get(1).overall().measured()).isEqualTo(3);
        assertThat(before.strategies().get(0).byK().get(1).overall().notMeasured()).isEqualTo(1);
    }

    // Scenario: No model answer
    @Test
    void aRunEmbedsEachQuestionOnceAndCreatesNoChatOrRetrievalLog() {
        int sessions = count("chat_session", "true");
        int logs = count("retrieval_log", "true");

        awaitFinished(service.startRun(request(List.of(1, 2))));

        assertThat(embeddings.get()).isEqualTo(4);
        assertThat(count("chat_session", "true")).isEqualTo(sessions);
        assertThat(count("retrieval_log", "true")).isEqualTo(logs);
    }

    // Scenario: Filters by split and type
    @Test
    void aRunTakesOnlyTheCasesItsFiltersChoose() {
        StartEvalRunRequest request = request(List.of(1)).toBuilder()
                .splits(List.of(CaseSplit.DEV)).questionTypes(List.of(QuestionType.MULTI_HOP)).build();

        EvalRunVO done = awaitFinished(service.startRun(request));

        assertThat(done.getCasesTotal()).isEqualTo(1);
        assertThat(done.getFilters()).isEqualTo(new EvalRunFiltersVO(List.of(QuestionType.MULTI_HOP),
                List.of(CaseSplit.DEV), null));
        assertThat(results(UUID.fromString(done.getId())).keySet()).containsExactly("Q-2");
    }

    // Scenario: A mismatched knowledge base fails the run
    @Test
    void aKnowledgeBaseOfAnotherEmbeddingIdentityFailsTheRunAtItsFirstCase() {
        recordIdentity(kbB, new EmbeddingIdentity("ollama", "bge-m3", "sha256:older",
                EmbeddingIdentity.DIMENSIONS, EmbeddingInput.TITLE.configName()));

        EvalRunVO done = awaitFinished(service.startRun(request(List.of(1))));

        assertThat(done.getStatus()).isEqualTo(Status.FAILED);
        assertThat(done.getReason()).isEqualTo(
                "Case Q-1: a knowledge base was embedded with another embedding identity; see the backend log");
        assertThat(done.getCasesDone()).isZero();
        assertThat(count("eval_result", "run_id = ?", UUID.fromString(done.getId()))).isZero();
        assertThat(embeddings.get()).isZero();
        assertThatThrownBy(() -> reports.getReport(UUID.fromString(done.getId())))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(409));
    }

    @Test
    void aFailingEmbeddingFailsTheRunAndNoFurtherCaseIsRetrieved() {
        AtomicInteger calls = new AtomicInteger();
        when(embeddingModel.embed(anyString())).thenAnswer(invocation -> {
            if (calls.incrementAndGet() == 2) {
                throw new ResourceAccessException("I/O error: Connection refused");
            }
            return queries.get(invocation.<String>getArgument(0));
        });

        EvalRunVO done = awaitFinished(service.startRun(request(List.of(1))));

        assertThat(done.getStatus()).isEqualTo(Status.FAILED);
        assertThat(done.getReason()).isEqualTo("Case Q-2: a service did not answer (is the embedding model running?)");
        assertThat(done.getCasesDone()).isEqualTo(1);
        assertThat(results(UUID.fromString(done.getId())).keySet()).containsExactly("Q-1");
        assertThat(calls.get()).isEqualTo(2);
    }

    // Scenario: Stopping a run
    @Test
    void aStoppedRunEndsBeforeItsNextCaseAndKeepsWhatItFinished() throws InterruptedException {
        gate = new CountDownLatch(1);
        embedding = new CountDownLatch(1);
        EvalRunVO started = service.startRun(request(List.of(1)));
        assertThat(embedding.await(30, TimeUnit.SECONDS)).isTrue();

        EvalRunVO asked = service.stopRun(UUID.fromString(started.getId()));
        gate.countDown();

        assertThat(asked.getStatus()).isEqualTo(Status.RUNNING);
        EvalRunVO done = awaitFinished(started);
        assertThat(done.getStatus()).isEqualTo(Status.STOPPED);
        assertThat(done.getCasesDone()).isEqualTo(1);
        assertThat(done.getFinishedAt()).isNotNull();
        assertThat(results(UUID.fromString(done.getId())).keySet()).containsExactly("Q-1");
    }

    // Scenario: Stopping a finished run
    @Test
    void stoppingAFinishedRunChangesNothing() {
        EvalRunVO done = awaitFinished(service.startRun(request(List.of(1))));

        EvalRunVO stopped = service.stopRun(UUID.fromString(done.getId()));

        assertThat(stopped).isEqualTo(done);
        assertThat(service.getRun(UUID.fromString(done.getId()))).isEqualTo(done);
    }

    // Scenario: A second run while one runs
    @Test
    void aSecondRunWhileOneRunsIsRefused() {
        gate = new CountDownLatch(1);
        EvalRunVO running = service.startRun(request(List.of(1)));

        assertThatThrownBy(() -> service.startRun(request(List.of(1))))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(409))
                .hasMessage("An evaluation run is already running.");
        assertThat(count("eval_run", "dataset_id = ?", dataset)).isEqualTo(1);

        gate.countDown();
        assertThat(awaitFinished(running).getStatus()).isEqualTo(Status.COMPLETED);
    }

    @Test
    void aRunMayStartAsSoonAsThePreviousOneIsFinished() {
        awaitFinished(service.startRun(request(List.of(1))));

        assertThat(awaitFinished(service.startRun(request(List.of(1)))).getStatus()).isEqualTo(Status.COMPLETED);
    }

    // Scenario: A run while an import runs
    @Test
    void aRunWhileAnImportRunsIsRefusedNamingTheImport() {
        UUID heldImport = work.start(BackgroundWork.Kind.IMPORT, "unused", id -> true, UUID::randomUUID);
        try {
            assertThatThrownBy(() -> service.startRun(request(List.of(1))))
                    .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(409))
                    .hasMessage("A benchmark import is running; start the evaluation run when it has finished.");
        } finally {
            work.finished(heldImport);
        }
        assertThat(count("eval_run", "dataset_id = ?", dataset)).isZero();
    }

    // Scenario: An import while a run runs (benchmark-import)
    @Test
    void anImportWhileARunRunsIsRefusedNamingTheRun() {
        gate = new CountDownLatch(1);
        EvalRunVO running = service.startRun(request(List.of(1)));
        int importsBefore = count("benchmark_import", "true");

        assertThatThrownBy(() -> imports.startImport())
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(409))
                .hasMessage("An evaluation run is running; start the import when it has finished.");
        assertThat(count("benchmark_import", "true")).isEqualTo(importsBefore);

        gate.countDown();
        assertThat(awaitFinished(running).getStatus()).isEqualTo(Status.COMPLETED);
    }

    // Scenario: A run interrupted by a restart
    @Test
    void aRunLeftRunningByARestartIsMarkedFailedWhenTheNextStarts() {
        UUID left = jdbcTemplate.queryForObject("""
                INSERT INTO eval_run (dataset_id, strategies, k_values, filters, status, cases_total)
                VALUES (?, '["naive"]', '[1]', '{}', 'RUNNING', 1) RETURNING id""", UUID.class, dataset);

        EvalRunVO next = service.startRun(request(List.of(1)));

        EvalRunVO interrupted = service.getRun(left);
        assertThat(interrupted.getStatus()).isEqualTo(Status.FAILED);
        assertThat(interrupted.getReason()).isEqualTo("Interrupted: the backend stopped while the run ran.");
        assertThat(interrupted.getFinishedAt()).isNotNull();
        assertThat(awaitFinished(next).getStatus()).isEqualTo(Status.COMPLETED);
    }

    // Scenario: An unknown strategy is refused
    @Test
    void anUnknownStrategyIsRefusedNamingTheField() {
        StartEvalRunRequest request = request(List.of(1)).toBuilder()
                .strategies(List.of("naive", "no-such-strategy")).build();

        assertRefused(request, 400, "strategies: unknown strategy no-such-strategy (registered: ");
    }

    @Test
    void repeatedStrategiesOrKValuesAreRefused() {
        StartEvalRunRequest strategies = request(List.of(1)).toBuilder().strategies(List.of("naive", "naive")).build();
        assertRefused(strategies, 400, "strategies: must not repeat a value");

        assertRefused(request(List.of(3, 1, 3)), 400, "kValues: must not repeat a value");
    }

    // Scenario: Filters that match no case are refused
    @Test
    void filtersThatMatchNoCaseAreRefused() {
        StartEvalRunRequest request = request(List.of(1)).toBuilder()
                .questionTypes(List.of(QuestionType.SIMPLE_RETRIEVAL)).splits(List.of(CaseSplit.TEST)).build();

        assertRefused(request, 400, "No case of the dataset matches the filters.");
    }

    @Test
    void aDatasetWithoutKnowledgeBasesIsRefused() {
        jdbcTemplate.update("DELETE FROM eval_dataset_kb WHERE dataset_id = ?", dataset);

        assertRefused(request(List.of(1)), 400, "datasetId: the dataset has no knowledge bases to search.");
    }

    @Test
    void anUnknownDatasetOrRunIsNotFound() {
        StartEvalRunRequest request = request(List.of(1)).toBuilder().datasetId(UUID.randomUUID()).build();

        assertRefused(request, 404, "Evaluation dataset not found: ");
        for (Runnable call : List.<Runnable>of(() -> service.getRun(UUID.randomUUID()),
                () -> service.stopRun(UUID.randomUUID()))) {
            assertThatThrownBy(call::run)
                    .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(404));
        }
    }

    // Scenarios: An Agentic run starts in the background; An Agentic run names its agent (ADR 097, ADR 100)
    @Test
    void anAgenticRunIsAcceptedAndKeepsItsAgentAsItWas() {
        UUID agent = agent("AGENTIC", kbB, kbA);

        when(chatClientRegistry.get(anyString())).thenThrow(new IllegalArgumentException("no such model"));

        EvalRunVO started = service.startRun(agenticRequest(agent));

        EvalRunAgentVO asStarted = new EvalRunAgentVO(agent.toString(), PREFIX + "agent", "AGENTIC", "deepseek-flash",
                List.of("payment_platform"), maxModelCalls, maxToolCalls);
        assertThat(started.getStatus()).isEqualTo(Status.RUNNING);
        assertThat(started.getKind()).isEqualTo(EvalRunVO.Kind.AGENT);
        assertThat(started.getStrategies()).containsExactly("agentic");
        assertThat(started.getKValues()).containsExactly(3, 5, 10);
        assertThat(started.getStrategySettings()).isEqualTo(Map.of("agentic",
                Map.of("candidates", candidates, "rerankCandidates", rerankCandidates)));
        assertThat(started.getAgent()).isEqualTo(asStarted);
        assertThat(started.getCasesTotal()).isEqualTo(4);
        assertThat(awaitFinished(started)).satisfies(done -> {
            assertThat(done.getStatus()).isEqualTo(Status.COMPLETED);
            assertThat(done.getCasesDone()).isEqualTo(4);
        });
        assertThat(count("eval_agent_case", "run_id = ? AND outcome = 'FAILED'", UUID.fromString(started.getId())))
                .isEqualTo(4);
        jdbcTemplate.update("UPDATE agent SET model = 'gemini-2.5-flash', name = 'evalrun-renamed' WHERE id = ?", agent);
        assertThat(service.getRun(UUID.fromString(started.getId())).getAgent()).isEqualTo(asStarted);
        jdbcTemplate.update("DELETE FROM agent WHERE id = ?", agent);
        assertThat(service.getRun(UUID.fromString(started.getId())).getAgent()).isEqualTo(asStarted);
    }

    // Scenario: An agent run starts in the background (a Hybrid agent)
    @Test
    void aHybridAgentRunIsAccepted() {
        UUID agent = agent("HYBRID", kbA, kbB);
        gate = new CountDownLatch(1);
        when(chatClientRegistry.get(anyString())).thenAnswer(invocation -> {
            gate.await(30, TimeUnit.SECONDS);
            throw new IllegalArgumentException("no such model");
        });

        EvalRunVO started = service.startRun(agenticRequest(agent));

        assertThat(started.getStatus()).isEqualTo(Status.RUNNING);
        assertThat(started.getKind()).isEqualTo(EvalRunVO.Kind.AGENT);
        assertThat(started.getStrategies()).containsExactly("hybrid");
        assertThat(started.getKValues()).containsExactly(3, 5, 10);
        assertThat(started.getStrategySettings()).isEqualTo(Map.of("hybrid",
                Map.of("candidates", candidates, "rerankCandidates", rerankCandidates)));
        // A fixed pipeline is offered no data tool packs and has no limits on calls.
        assertThat(started.getAgent()).isEqualTo(new EvalRunAgentVO(agent.toString(), PREFIX + "agent", "HYBRID",
                "deepseek-flash", List.of(), null, null));
        assertThat(started.getCasesTotal()).isEqualTo(4);
        service.stopRun(UUID.fromString(started.getId()));
        gate.countDown();
        awaitFinished(started);
    }

    // Scenarios: The file is not set; Only cases that give every fact
    @Test
    void aRunOfACaseThatHoldsFactsBackNeedsTheSimulatedUsersFile() {
        UUID agent = agent("AGENTIC", kbA, kbB);
        jdbcTemplate.update("UPDATE eval_case SET conversation = '{\"max_clarification_turns\": 2}'::jsonb "
                + "WHERE dataset_id = ? AND external_id = 'Q-4'", dataset);
        Object target = AopTestUtils.getTargetObject(service);
        Object file = ReflectionTestUtils.getField(target, "simulatedUserFile");
        try {
            ReflectionTestUtils.setField(target, "simulatedUserFile", "");
            assertRefused(agenticRequest(agent), 400,
                    "A chosen case holds facts back, and THINKXECAI_SIMULATED_USER names no file");
            ReflectionTestUtils.setField(target, "simulatedUserFile", "src/test/resources/no-such-file.json");
            assertRefused(agenticRequest(agent), 400, "A chosen case holds facts back, and the file "
                    + "THINKXECAI_SIMULATED_USER names cannot be used: the file cannot be read.");
            // A value that is no path is refused without being repeated: the setting is private.
            ReflectionTestUtils.setField(target, "simulatedUserFile", "private-keywords\u0000.json");
            assertThatThrownBy(() -> service.startRun(agenticRequest(agent)))
                    .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(400))
                    .hasMessage("A chosen case holds facts back, and THINKXECAI_SIMULATED_USER is not a path.");
            // A retrieval run never meets the simulated user.
            awaitFinished(service.startRun(request(List.of(3))));

            ReflectionTestUtils.setField(target, "simulatedUserFile", "");
            when(chatClientRegistry.get(anyString())).thenThrow(new IllegalArgumentException("no such model"));
            EvalRunVO started = service.startRun(agenticRequest(agent).toBuilder()
                    .questionTypes(List.of(QuestionType.SIMPLE_RETRIEVAL)).build());
            assertThat(started.getCasesTotal()).isEqualTo(1);
            awaitFinished(started);
        } finally {
            ReflectionTestUtils.setField(target, "simulatedUserFile", file);
        }
    }

    // Scenario: An agent over other knowledge bases is refused
    @Test
    void anAgentThatDoesNotFitTheDatasetIsRefused() {
        UUID other = insertKnowledgeBase(PREFIX + "other");
        UUID unknown = UUID.randomUUID();

        assertRefused(agenticRequest(unknown), 404, "Agent not found: " + unknown);
        for (UUID[] kbs : new UUID[][] {{}, {kbA}, {kbA, kbB, other}, {kbA, other}}) {
            assertRefused(agenticRequest(agent("AGENTIC", kbs)), 400,
                    "agentId: the agent's knowledge bases must be exactly the dataset's");
        }
    }

    // Scenario: An agent with optional tools is refused
    @Test
    void anAgentWithOptionalToolsIsRefused() {
        UUID agent = agent("AGENTIC", kbA, kbB);
        jdbcTemplate.update("UPDATE agent SET allowed_tools = '[\"emailTool\"]' WHERE id = ?", agent);

        assertRefused(agenticRequest(agent), 400, "agentId: the agent has optional tools (emailTool)");
    }

    // Scenarios: An agent being evaluated is edited; The run has ended
    @Test
    void anAgentIsNotChangedWhileARunAsksItsCases() {
        gate = new CountDownLatch(1);
        when(chatClientRegistry.get(anyString())).thenAnswer(invocation -> {
            gate.await(30, TimeUnit.SECONDS);
            throw new IllegalArgumentException("no such model");
        });
        UUID agent = agent("AGENTIC", kbA, kbB);
        UUID other = agent("AGENTIC", kbA);
        UUID unusedKb = insertKnowledgeBase(PREFIX + "unused");
        UpdateAgentRequest edit = new UpdateAgentRequest();
        edit.setDescription("edited");
        UpdateKnowledgeBaseRequest rename = new UpdateKnowledgeBaseRequest();
        rename.setDescription("renamed");

        EvalRunVO started = service.startRun(agenticRequest(agent));

        for (Runnable change : List.<Runnable>of(() -> agents.updateAgent(agent, edit), () -> agents.deleteAgent(agent),
                () -> knowledgeBases.deleteKnowledgeBase(kbA), () -> knowledgeBases.updateKnowledgeBase(kbA, rename))) {
            assertThatThrownBy(change::run)
                    .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(409))
                    .hasMessageContaining("being evaluated; stop the run or wait until it finishes.");
        }
        assertThat(count("agent", "id = ? AND description IS DISTINCT FROM 'edited'", agent)).isEqualTo(1);
        assertThat(count("knowledge_base", "id = ? AND description IS DISTINCT FROM 'renamed'", kbA)).isEqualTo(1);
        agents.updateAgent(other, edit);
        knowledgeBases.updateKnowledgeBase(unusedKb, rename);
        knowledgeBases.deleteKnowledgeBase(unusedKb);

        service.stopRun(UUID.fromString(started.getId()));
        gate.countDown();
        awaitFinished(started);
        assertThat(agents.updateAgent(agent, edit).getDescription()).isEqualTo("edited");
        assertThat(knowledgeBases.updateKnowledgeBase(kbA, rename).getDescription()).isEqualTo("renamed");
        agents.deleteAgent(agent);
        assertThat(count("agent", "id = ?", agent)).isZero();
    }

    // Scenario: A retrieval run locks no agent
    @Test
    void agentsAndTheirKnowledgeBasesStayEditableDuringARetrievalRun() {
        gate = new CountDownLatch(1);
        UUID agent = agent("AGENTIC", kbA, kbB);
        UpdateAgentRequest edit = new UpdateAgentRequest();
        edit.setDescription("edited");

        EvalRunVO started = service.startRun(request(List.of(1)));

        assertThat(service.getRun(UUID.fromString(started.getId())).getStatus()).isEqualTo(Status.RUNNING);
        assertThat(agents.updateAgent(agent, edit).getDescription()).isEqualTo("edited");
    }

    // Scenario: A run an earlier backend left
    @Test
    void aRunLeftRunningByAnEarlierBackendLocksNoAgent() {
        UUID agent = agent("AGENTIC", kbA, kbB);
        jdbcTemplate.update("""
                INSERT INTO eval_run (dataset_id, kind, agent_id, agent, strategies, k_values, filters, status, cases_total)
                VALUES (?, 'AGENT', ?, '{}', '["agentic"]', '[3]', '{}', 'RUNNING', 1)""", dataset, agent);

        agents.deleteAgent(agent);

        assertThat(count("agent", "id = ?", agent)).isZero();
        jdbcTemplate.update("DELETE FROM eval_run WHERE dataset_id = ?", dataset);
    }

    // Scenario: Both kinds at once are refused (and neither)
    @Test
    void aRunOfBothKindsOrOfNeitherIsRefused() {
        StartEvalRunRequest agentic = agenticRequest(agent("AGENTIC", kbA, kbB));

        assertRefused(agentic.toBuilder().strategies(List.of("naive")).kValues(List.of(3)).build(), 400, "agentId:");
        assertRefused(agentic.toBuilder().strategies(List.of("naive")).build(), 400, "agentId:");
        assertRefused(agentic.toBuilder().kValues(List.of(3)).build(), 400, "agentId:");
        assertRefused(agentic.toBuilder().agentId(null).build(), 400, "strategies:");
        assertRefused(request(null), 400, "kValues:");
        assertRefused(request(List.of(3)).toBuilder().strategies(null).build(), 400, "strategies:");
    }

    private UUID agent(String mode, UUID... kbs) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO agent (name, model, rag_mode, allowed_tool_packs, allowed_kbs)
                VALUES ('evalrun-agent', 'deepseek-flash', ?, '["payment_platform"]', to_jsonb(?::text[]))
                RETURNING id""", UUID.class, mode,
                "{" + String.join(",", Stream.of(kbs).map(UUID::toString).toList()) + "}");
    }

    private StartEvalRunRequest agenticRequest(UUID agentId) {
        return StartEvalRunRequest.builder().datasetId(dataset).agentId(agentId).build();
    }

    private void assertRefused(StartEvalRunRequest request, int code, String message) {
        int runsBefore = count("eval_run", "true");
        assertThatThrownBy(() -> service.startRun(request))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(code))
                .hasMessageStartingWith(message);
        assertThat(count("eval_run", "true")).isEqualTo(runsBefore);
    }

    private StartEvalRunRequest request(List<Integer> kValues) {
        return StartEvalRunRequest.builder()
                .datasetId(dataset).strategies(List.of("naive")).kValues(kValues).build();
    }

    /** The BM25 score of every section of knowledge base A that holds "content", as {@code searchKeywords} ranks. */
    private Map<UUID, Float> keywordScores() {
        Map<UUID, Float> scores = new HashMap<>();
        jdbcTemplate.query("""
                SELECT id, pdb.score(id) AS score FROM chunk_bge_m3
                WHERE (title ||| 'content' OR content ||| 'content') AND kb_id = ANY(ARRAY[?::uuid])
                ORDER BY score DESC, id LIMIT 50""",
                row -> { scores.put(row.getObject("id", UUID.class), row.getFloat("score")); }, kbA);
        return scores;
    }

    private long keywordIndexFile() {
        return jdbcTemplate.queryForObject("SELECT pg_relation_filenode('chunk_bge_m3_bm25')", Long.class);
    }

    private EvalRunVO awaitFinished(EvalRunVO run) {
        UUID id = UUID.fromString(run.getId());
        Instant deadline = Instant.now().plus(Duration.ofSeconds(60));
        EvalRunVO read = service.getRun(id);
        while (read.getStatus() == Status.RUNNING && Instant.now().isBefore(deadline)) {
            sleep();
            read = service.getRun(id);
        }
        return read;
    }

    /** Each result of the run's strategy {@code naive}, by its case's external id, in the stored order. */
    private Map<String, Map<String, Object>> results(UUID run) {
        Map<String, Map<String, Object>> byCase = new LinkedHashMap<>();
        jdbcTemplate.queryForList("""
                SELECT c.external_id, r.retrieved::text AS retrieved, r.relevant::text AS relevant,
                       r.metrics::text AS metrics
                FROM eval_result r JOIN eval_case c ON c.id = r.case_id
                WHERE r.run_id = ? AND r.strategy = 'naive'
                ORDER BY c.external_id""", run)
                .forEach(row -> byCase.put((String) row.get("external_id"), row));
        return byCase;
    }

    private static List<UUID> ranked(Map<String, Object> result) {
        return ids(result.get("retrieved"));
    }

    /** As stored, as text: an unaligned piece kept by mistake would show as "null". */
    private static List<String> relevant(Map<String, Object> result) {
        List<String> ids = new ArrayList<>();
        read(result.get("relevant")).forEach(id -> ids.add(id.asText()));
        return ids;
    }

    private static List<UUID> ids(Object json) {
        List<UUID> ids = new ArrayList<>();
        read(json).forEach(id -> ids.add(UUID.fromString(id.asText())));
        return ids;
    }

    private static JsonNode metrics(Map<String, Object> result) {
        return read(result.get("metrics"));
    }

    private static double metric(Map<String, Object> result, int k, String name) {
        return metrics(result).path(Integer.toString(k)).path(name).asDouble(Double.NaN);
    }

    private static JsonNode read(Object json) {
        try {
            return JSON.readTree((String) json);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void insertCase(String externalId, QuestionType type, CaseSplit split, int difficulty, String evidence,
                            float[] query) {
        String question = "Question " + externalId + "?";
        queries.put(question, query);
        jdbcTemplate.update("""
                INSERT INTO eval_case (dataset_id, external_id, question, question_type, difficulty, split,
                                       expected_evidence, alignment_status, source)
                VALUES (?, ?, ?, ?, ?, ?, ?::jsonb, 'ALIGNED', 'BENCHMARK')""",
                dataset, externalId, question, type.name(), difficulty, split.name(), evidence);
    }

    /** Document evidence aligned to each chunk; a null chunk is a piece that did not align. */
    private static String evidence(UUID... chunks) {
        List<String> documents = new ArrayList<>();
        for (int i = 0; i < chunks.length; i++) {
            documents.add(chunks[i] == null
                    ? "{\"evidenceId\": \"doc:D#c" + i + "\", \"docId\": \"D\", \"section\": \"Gone\", "
                    + "\"chunkId\": null, \"reason\": \"NO_CHUNK_WITH_HEADING\"}"
                    : "{\"evidenceId\": \"doc:D#c" + i + "\", \"docId\": \"D\", \"section\": \"S\", "
                    + "\"chunkId\": \"" + chunks[i] + "\", \"reason\": null}");
        }
        return "{\"documents\": [" + String.join(", ", documents) + "], \"records\": []}";
    }

    private UUID insertChunk(UUID kbId, UUID docId, String title, float[] embedding) {
        ChunkEntity chunk = ChunkEntity.builder()
                .kbId(kbId).docId(docId).title(title).content(title + " content").embedding(embedding).build();
        chunkMapper.insert(chunk);
        recordTestIdentity(kbId);
        return chunk.getId();
    }

    private static float[] vector(Object... dimensionValuePairs) {
        float[] v = new float[EmbeddingIdentity.DIMENSIONS];
        for (int i = 0; i < dimensionValuePairs.length; i += 2) {
            v[(int) dimensionValuePairs[i]] = (float) dimensionValuePairs[i + 1];
        }
        return v;
    }

    private int count(String table, String where, Object... args) {
        return countRows(table, where, args);
    }

    private static void sleep() {
        try {
            Thread.sleep(50);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static Path createDirectory() {
        try {
            return Files.createTempDirectory("thinkxecai-evalrun-");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
