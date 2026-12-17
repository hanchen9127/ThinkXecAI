package com.thinkxecai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.benchmark.BenchmarkCase;
import com.thinkxecai.benchmark.BenchmarkCaseParser;
import com.thinkxecai.benchmark.BenchmarkFixture;
import com.thinkxecai.benchmark.EvidenceAligner.Reason;
import com.thinkxecai.db.OwnDatabase;
import com.thinkxecai.exception.BizException;
import com.thinkxecai.model.vo.BenchmarkImportReportVO;
import com.thinkxecai.model.vo.BenchmarkImportVO;
import com.thinkxecai.model.vo.BenchmarkImportVO.Status;
import com.thinkxecai.model.vo.UnalignedEvidenceVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import com.thinkxecai.benchmark.BenchmarkImporter;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.ResourceAccessException;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

/**
 * The benchmark import end to end (spec benchmark-import), on copies of the project's fixture, with the embedding
 * model mocked. Imports commit on their own thread, so these tests are not rolled back: they clean up after
 * themselves by release id and knowledge-base name. They have a database of their own ({@link OwnDatabase}).
 */
@ContextConfiguration(initializers = OwnDatabase.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class BenchmarkImportServiceTest extends ServiceTestSupport {

    private static final Path ROOT = createDirectory("thinkxecai-benchmark-");
    private static final Path RELEASE = ROOT.resolve("release");
    private static final Path STORAGE = createDirectory("thinkxecai-benchmark-storage-");
    private static final String RELEASE_ID = BenchmarkFixture.RELEASE_ID;
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String CASES = "benchmark/resolved/resolved_blueprints.jsonl";
    private static final String CHUNK_INDEX = "data/index/knowledge_chunks.jsonl";

    @Autowired
    private BenchmarkImportFacadeService service;

    @MockitoBean
    private EmbeddingModel embeddingModel;

    /** The real importer; held by {@link #afterRun}, its worker stays busy after the import's row is finished. */
    @MockitoSpyBean
    private BenchmarkImporter importer;

    private volatile CountDownLatch afterRun = new CountDownLatch(0);

    /** Embedding calls answered so far; {@link #failAtCall} makes that call fail as an unreachable service. */
    private final AtomicInteger embeddingCalls = new AtomicInteger();
    private volatile int failAtCall = -1;
    /** Held closed, the first embedding call waits, so the import stays RUNNING. */
    private volatile CountDownLatch gate = new CountDownLatch(0);

    @DynamicPropertySource
    static void useTheFixtureCopy(DynamicPropertyRegistry registry) {
        registry.add("thinkxecai.benchmark.dataset-path", RELEASE::toString);
        registry.add("thinkxecai.document.storage-path", STORAGE::toString);
    }

    @BeforeEach
    void freshFixtureCopyAndEmbeddings() {
        deleteRecursively(RELEASE);
        BenchmarkFixture.copyTo(RELEASE);
        when(embeddingModel.embed(anyList())).thenAnswer(invocation -> {
            gate.await(30, TimeUnit.SECONDS);
            if (embeddingCalls.incrementAndGet() == failAtCall) {
                throw new ResourceAccessException("I/O error: Connection refused");
            }
            List<?> titles = invocation.getArgument(0);
            List<float[]> vectors = new ArrayList<>();
            for (int i = 0; i < titles.size(); i++) {
                float[] vector = new float[1024];
                vector[i % 1024] = 1f;
                vectors.add(vector);
            }
            return vectors;
        });
        doAnswer(invocation -> {
            invocation.callRealMethod();
            afterRun.await(30, TimeUnit.SECONDS);
            return null;
        }).when(importer).run(any(), any());
    }

    @AfterEach
    void removeWhatTheImportsCreated() {
        gate.countDown();
        afterRun.countDown();
        awaitNoneRunning();
        jdbcTemplate.update("DELETE FROM knowledge_base WHERE name LIKE 'fixture-%'");
        jdbcTemplate.update("DELETE FROM eval_dataset WHERE release_id LIKE 'fixture-%'");
        jdbcTemplate.update("DELETE FROM benchmark_import WHERE release_id LIKE 'fixture-%' OR release_id = 'left-running'");
        OwnDatabase.clearRecords(jdbcTemplate);
    }

    // Scenarios: An import completes in the background; Corpora become knowledge bases
    @Test
    void anImportRunsInTheBackgroundAndFillsOneKnowledgeBasePerCorpus() {
        gate = new CountDownLatch(1);

        BenchmarkImportVO started = service.startImport();

        assertThat(started.getStatus()).isEqualTo(Status.RUNNING);
        assertThat(started.getReleaseId()).isEqualTo(RELEASE_ID);
        assertThat(started.getFinishedAt()).isNull();
        assertThat(service.getImport(UUID.fromString(started.getId())).getStatus()).isEqualTo(Status.RUNNING);

        gate.countDown();
        BenchmarkImportVO done = awaitFinished(started);

        assertThat(done.getStatus()).isEqualTo(Status.COMPLETED);
        assertThat(done.getFinishedAt()).isNotNull();
        assertThat(jdbcTemplate.queryForList(
                "SELECT name FROM knowledge_base WHERE name LIKE 'fixture-bench-v1 · %' ORDER BY name", String.class))
                .containsExactly("fixture-bench-v1 · api_reference", "fixture-bench-v1 · changelog",
                        "fixture-bench-v1 · guides", "fixture-bench-v1 · policies", "fixture-bench-v1 · tickets");
        assertThat(jdbcTemplate.queryForList("SELECT d.source_metadata ->> 'doc_id' FROM document d "
                + "JOIN knowledge_base k ON k.id = d.kb_id WHERE k.name = 'fixture-bench-v1 · guides' ORDER BY 1",
                String.class)).containsExactly("FX-DOC-005", "FX-DOC-006");
        assertThat(count("document d JOIN knowledge_base k ON k.id = d.kb_id", "k.name LIKE 'fixture-bench-v1 · %'"))
                .isEqualTo(10);
        assertThat(count("chunk_bge_m3 c JOIN knowledge_base k ON k.id = c.kb_id", "k.name LIKE 'fixture-bench-v1 · %'"))
                .isEqualTo(30);
    }

    // Scenario: Each corpus has its tool name
    @Test
    void eachCorpusIsRecordedWithItsToolName() {
        awaitFinished(service.startImport());

        assertThat(jdbcTemplate.queryForList("SELECT k.corpus, k.tool_name, b.name FROM eval_dataset_kb k "
                + "JOIN eval_dataset d ON d.id = k.dataset_id JOIN knowledge_base b ON b.id = k.kb_id "
                + "WHERE d.release_id = ? ORDER BY k.corpus", RELEASE_ID))
                .extracting(row -> row.get("corpus"), row -> row.get("tool_name"), row -> row.get("name"))
                .containsExactly(tuple("api_reference", "search_api_reference", "fixture-bench-v1 · api_reference"),
                        tuple("changelog", "search_changelog", "fixture-bench-v1 · changelog"),
                        tuple("guides", "search_guides", "fixture-bench-v1 · guides"),
                        tuple("policies", "search_policies", "fixture-bench-v1 · policies"),
                        tuple("tickets", "search_tickets", "fixture-bench-v1 · tickets"));
    }

    // Scenarios: The report lists every unaligned piece; The report counts the records; An imported dataset names its release
    @Test
    void theReportCountsTheReleaseAndListsEveryUnalignedPiece() throws IOException {
        BenchmarkImportVO done = awaitFinished(service.startImport());

        BenchmarkImportReportVO report = done.getReport();
        assertThat(report.getKnowledgeBases()).isEqualTo(5);
        assertThat(report.getDocuments()).isEqualTo(10);
        assertThat(report.getCases()).isEqualTo(8);
        assertThat(report.getAlignedCases()).isEqualTo(6);
        assertThat(report.getPartialCases()).isEqualTo(2);
        assertThat(report.getUnaligned()).containsExactly(
                new UnalignedEvidenceVO("FX-Q-007", "doc:FX-DOC-006#c004", Reason.NO_CHUNK_WITH_HEADING),
                new UnalignedEvidenceVO("FX-Q-008", "doc:FX-DOC-010#c009", Reason.NOT_IN_CHUNK_INDEX));
        assertThat(report.getRecords()).containsExactlyInAnyOrderEntriesOf(Map.ofEntries(Map.entry("account", 2),
                Map.entry("plan_change", 1), Map.entry("feature_flag", 2), Map.entry("api_key", 2),
                Map.entry("customer", 2), Map.entry("payment", 3), Map.entry("refund", 1),
                Map.entry("subscription", 1), Map.entry("invoice", 2), Map.entry("invoice_payment_attempt", 1),
                Map.entry("event", 2), Map.entry("webhook_endpoint", 1), Map.entry("webhook_delivery", 2),
                Map.entry("webhook_delivery_attempt", 2), Map.entry("api_request", 2), Map.entry("usage_bucket", 1),
                Map.entry("service_incident", 2)));

        Map<String, Object> dataset = jdbcTemplate.queryForMap(
                "SELECT id, source, manifest_sha256 FROM eval_dataset WHERE release_id = ?", RELEASE_ID);
        assertThat(dataset.get("source")).isEqualTo("BENCHMARK");
        assertThat(dataset.get("manifest_sha256"))
                .isEqualTo(Files.readString(RELEASE.resolve(BenchmarkFixture.CHECKSUM)).split("\\s+")[0]);
        assertThat(done.getDatasetId()).isEqualTo(dataset.get("id").toString());
    }

    // Scenarios: A case with unaligned evidence is partial; Evidence aligns to its section's chunk
    @Test
    void aCaseKeepsBothItsAlignedAndItsUnalignedEvidence() throws IOException {
        awaitFinished(service.startImport());

        Map<String, Object> row = jdbcTemplate.queryForMap("SELECT c.alignment_status, c.expected_evidence::text AS ev "
                + "FROM eval_case c JOIN eval_dataset d ON d.id = c.dataset_id "
                + "WHERE d.release_id = ? AND c.external_id = 'FX-Q-007'", RELEASE_ID);
        assertThat(row.get("alignment_status")).isEqualTo("PARTIAL");
        JsonNode documents = JSON.readTree((String) row.get("ev")).get("documents");
        UUID chunk = jdbcTemplate.queryForObject("SELECT c.id FROM chunk_bge_m3 c JOIN knowledge_base k ON k.id = c.kb_id "
                + "WHERE k.name = 'fixture-bench-v1 · guides' AND c.title = 'What happens next'", UUID.class);
        assertThat(documents.get(0).get("chunkId").asText()).isEqualTo(chunk.toString());
        assertThat(documents.get(0).get("reason").isNull()).isTrue();
        assertThat(documents.get(1).get("chunkId").isNull()).isTrue();
        assertThat(documents.get(1).get("reason").asText()).isEqualTo("NO_CHUNK_WITH_HEADING");
        assertThat(jdbcTemplate.queryForList("SELECT c.external_id FROM eval_case c JOIN eval_dataset d "
                + "ON d.id = c.dataset_id WHERE d.release_id = ? AND c.alignment_status = 'ALIGNED' ORDER BY 1",
                String.class, RELEASE_ID)).hasSize(6).doesNotContain("FX-Q-007", "FX-Q-008");
    }

    // Scenario: A case keeps its fields
    @Test
    void eachCaseIsStoredWithEveryFieldItWasReadWith() throws IOException {
        awaitFinished(service.startImport());

        List<String> records = Files.readAllLines(RELEASE.resolve(CASES), StandardCharsets.UTF_8).stream()
                .filter(line -> !line.isBlank()).toList();
        assertThat(records).hasSize(8);
        for (String record : records) {
            BenchmarkCase read = BenchmarkCaseParser.parse(JSON.readTree(record));
            Map<String, Object> row = jdbcTemplate.queryForMap("SELECT c.question, c.question_type, c.difficulty, "
                    + "c.split, c.as_of, c.api_version_context, c.reference_answer, "
                    + "c.required_assertions::text AS required_assertions, c.negative_assertions::text AS negative_assertions, "
                    + "c.required_tools::text AS required_tools, c.expected_hops::text AS expected_hops, "
                    + "c.forbidden_shortcuts::text AS forbidden_shortcuts, c.conversation::text AS conversation, "
                    + "c.source, c.source_record::text AS source_record FROM eval_case c "
                    + "JOIN eval_dataset d ON d.id = c.dataset_id WHERE d.release_id = ? AND c.external_id = ?",
                    RELEASE_ID, read.externalId());

            assertThat(row.get("question")).as(read.externalId()).isEqualTo(read.question());
            assertThat(row.get("question_type")).as(read.externalId()).isEqualTo(read.questionType());
            assertThat(row.get("difficulty")).as(read.externalId()).isEqualTo(read.difficulty());
            assertThat(row.get("split")).as(read.externalId()).isEqualTo(read.split());
            assertThat(((java.sql.Timestamp) row.get("as_of")).toInstant()).as(read.externalId())
                    .isEqualTo(read.asOf().toInstant());
            assertThat(row.get("api_version_context")).as(read.externalId()).isEqualTo(read.apiVersionContext());
            assertThat(row.get("reference_answer")).as(read.externalId()).isEqualTo(read.referenceAnswer());
            assertSameJson(row, "required_assertions", read.requiredAssertions());
            assertSameJson(row, "negative_assertions", read.negativeAssertions());
            assertSameJson(row, "required_tools", read.requiredTools());
            assertSameJson(row, "expected_hops", read.expectedHops());
            assertSameJson(row, "forbidden_shortcuts", read.forbiddenShortcuts());
            assertSameJson(row, "conversation", read.conversation());
            assertSameJson(row, "source_record", read.sourceRecord());
            assertThat(row.get("source")).isEqualTo("BENCHMARK");
        }
        // One single-turn case and one multi-turn case at least, so both shapes of conversation were compared.
        assertThat(count("eval_case c JOIN eval_dataset d ON d.id = c.dataset_id",
                "d.release_id = 'fixture-bench-v1' AND c.conversation IS NULL")).isPositive();
        assertThat(count("eval_case c JOIN eval_dataset d ON d.id = c.dataset_id",
                "d.release_id = 'fixture-bench-v1' AND c.conversation IS NOT NULL")).isPositive();
    }

    // Scenario: The report lists every unaligned piece (evidence in a document the release does not hold)
    @Test
    void evidenceInADocumentThatWasNotImportedIsReportedSo() throws IOException {
        // The chunk index now places a piece FX-Q-008 cites in a document the release does not hold.
        Path index = RELEASE.resolve(CHUNK_INDEX);
        String row = JSON.writeValueAsString(Map.of("evidence_id", "doc:FX-DOC-010#c009", "doc_id", "FX-DOC-099",
                "source_path", "data/knowledge/tickets/FX-DOC-099_closed_ticket.md", "section", "Closed",
                "tool", "search_tickets"));
        String text = Files.readString(index, StandardCharsets.UTF_8);
        Files.writeString(index, text + (text.endsWith("\n") ? "" : "\n") + row + "\n", StandardCharsets.UTF_8);
        BenchmarkFixture.rehash(RELEASE);

        BenchmarkImportVO done = awaitFinished(service.startImport());

        assertThat(done.getStatus()).isEqualTo(Status.COMPLETED);
        assertThat(done.getReport().getUnaligned()).contains(
                new UnalignedEvidenceVO("FX-Q-008", "doc:FX-DOC-010#c009", Reason.DOCUMENT_NOT_IMPORTED));
    }

    // Scenario: A document the upload refuses fails the import
    @Test
    void aDocumentTheUploadRefusesFailsTheImportNamingIt() throws IOException {
        // No heading left: the release's checks pass, but the upload needs one to make a section.
        Path document = RELEASE.resolve("data/knowledge/tickets/FX-DOC-010_ticket_station_full.md");
        Files.writeString(document, Files.readString(document, StandardCharsets.UTF_8)
                .replaceAll("(?m)^#+ ", ""), StandardCharsets.UTF_8);
        BenchmarkFixture.rehash(RELEASE);

        BenchmarkImportVO done = awaitFinished(service.startImport());

        assertThat(done.getStatus()).isEqualTo(Status.FAILED);
        assertThat(done.getReason()).startsWith(
                "Failed while uploading data/knowledge/tickets/FX-DOC-010_ticket_station_full.md: ")
                .contains("has no heading with text");
        assertThat(done.getReport()).isNull();
    }

    // Scenario: Importing the same release twice
    @Test
    void importingTheSameReleaseAgainAddsNothing() {
        BenchmarkImportVO first = awaitFinished(service.startImport());
        List<Integer> before = sizes();
        int calls = embeddingCalls.get();

        BenchmarkImportVO second = awaitFinished(service.startImport());

        assertThat(second.getStatus()).isEqualTo(Status.COMPLETED);
        assertThat(second.getId()).isNotEqualTo(first.getId());
        assertThat(second.getDatasetId()).isEqualTo(first.getDatasetId());
        assertThat(second.getReport()).isEqualTo(first.getReport());
        assertThat(sizes()).isEqualTo(before);
        assertThat(embeddingCalls.get()).isEqualTo(calls);
    }

    // Scenario: A failed import is finished by the next one
    @Test
    void aFailedImportKeepsWhatItFinishedAndTheNextOneCompletesIt() {
        failAtCall = 4;

        BenchmarkImportVO failed = awaitFinished(service.startImport());

        assertThat(failed.getStatus()).isEqualTo(Status.FAILED);
        assertThat(failed.getReason()).isEqualTo("Failed while uploading "
                + "data/knowledge/changelog/FX-DOC-008_release_1_4.md: a service did not answer (is the embedding "
                + "model running?)");
        assertThat(count("document d JOIN knowledge_base k ON k.id = d.kb_id", "k.name LIKE 'fixture-bench-v1 · %'"))
                .isEqualTo(3);
        assertThat(count("eval_case c JOIN eval_dataset d ON d.id = c.dataset_id", "d.release_id = 'fixture-bench-v1'"))
                .isZero();

        failAtCall = -1;
        embeddingCalls.set(0);
        BenchmarkImportVO completed = awaitFinished(service.startImport());

        assertThat(completed.getStatus()).isEqualTo(Status.COMPLETED);
        assertThat(completed.getDatasetId()).isEqualTo(failed.getDatasetId());
        assertThat(embeddingCalls.get()).isEqualTo(7);
        assertThat(jdbcTemplate.queryForList("SELECT d.source_metadata ->> 'doc_id' FROM document d "
                + "JOIN knowledge_base k ON k.id = d.kb_id WHERE k.name LIKE 'fixture-bench-v1 · %' ORDER BY 1",
                String.class)).containsExactly("FX-DOC-001", "FX-DOC-002", "FX-DOC-003", "FX-DOC-004", "FX-DOC-005",
                "FX-DOC-006", "FX-DOC-007", "FX-DOC-008", "FX-DOC-009", "FX-DOC-010");
        assertThat(count("knowledge_base", "name LIKE 'fixture-bench-v1 · %'")).isEqualTo(5);
        assertThat(completed.getReport().getCases()).isEqualTo(8);
    }

    // Scenario: Importing the same release twice (a knowledge base deleted by hand in between)
    @Test
    void aKnowledgeBaseDeletedByHandIsCreatedAgainAndItsCasesPointAtTheNewChunks() {
        awaitFinished(service.startImport());
        UUID oldChunk = whatHappensNextChunk();
        jdbcTemplate.update("DELETE FROM knowledge_base WHERE name = 'fixture-bench-v1 · guides'");

        BenchmarkImportVO again = awaitFinished(service.startImport());

        assertThat(again.getStatus()).isEqualTo(Status.COMPLETED);
        UUID newChunk = whatHappensNextChunk();
        assertThat(newChunk).isNotEqualTo(oldChunk);
        assertThat(jdbcTemplate.queryForObject("SELECT c.expected_evidence -> 'documents' -> 0 ->> 'chunkId' "
                + "FROM eval_case c JOIN eval_dataset d ON d.id = c.dataset_id "
                + "WHERE d.release_id = ? AND c.external_id = 'FX-Q-007'", String.class, RELEASE_ID))
                .isEqualTo(newChunk.toString());
        assertThat(again.getReport().getAlignedCases()).isEqualTo(6);
    }

    // Scenario: A release imported before records were
    @Test
    void aReleaseWhoseRecordsAreMissingGetsThemWhenImportedAgain() {
        awaitFinished(service.startImport());
        List<Integer> before = sizes();
        OwnDatabase.clearRecords(jdbcTemplate);
        int calls = embeddingCalls.get();

        BenchmarkImportVO again = awaitFinished(service.startImport());

        assertThat(again.getStatus()).isEqualTo(Status.COMPLETED);
        assertThat(sizes()).isEqualTo(before);
        assertThat(count("payment_platform.payment", "true")).isEqualTo(3);
        assertThat(embeddingCalls.get()).isEqualTo(calls);
    }

    // Scenario: A report from before records were imported
    @Test
    void aReportStoredBeforeRecordsWereImportedHasNoRecordCounts() {
        UUID id = jdbcTemplate.queryForObject("""
                INSERT INTO benchmark_import (release_id, status, report, finished_at)
                VALUES ('fixture-old', 'COMPLETED', '{"knowledgeBases": 5, "documents": 10, "cases": 8,
                        "alignedCases": 6, "partialCases": 2, "unaligned": []}', now()) RETURNING id""", UUID.class);

        BenchmarkImportReportVO report = service.getImport(id).getReport();

        assertThat(report.getDocuments()).isEqualTo(10);
        assertThat(report.getRecords()).isNull();
    }

    // Scenario: A value of the wrong type fails the import
    @Test
    void aRecordThatDoesNotFitFailsTheImportBeforeAnyDocument() {
        BenchmarkFixture.changeRecords(RELEASE, "UPDATE refunds SET created_at = 'yesterday'");
        BenchmarkFixture.rehash(RELEASE);

        BenchmarkImportVO done = awaitFinished(service.startImport());

        assertThat(done.getStatus()).isEqualTo(Status.FAILED);
        assertThat(done.getReason())
                .isEqualTo("Failed while storing the records: refund record 1: created_at is not a time with its zone");
        assertThat(recordCount()).isZero();
        assertThat(embeddingCalls.get()).isZero();
    }

    // Scenario: Another release while records are stored
    @Test
    void anotherReleaseIsRefusedWhileRecordsAreStored() {
        awaitFinished(service.startImport());
        List<Integer> before = sizes();
        BenchmarkFixture.renameRelease(RELEASE, "fixture-bench-v2");

        assertThatThrownBy(() -> service.startImport())
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(409))
                .hasMessageStartingWith("The records of release fixture-bench-v1 are stored");
        assertThat(sizes()).isEqualTo(before);
        assertThat(count("benchmark_import", "true")).isEqualTo(1);
    }

    // Scenario: Another release becomes another dataset
    @Test
    void anotherReleaseBecomesAnotherDataset() {
        BenchmarkImportVO first = awaitFinished(service.startImport());
        OwnDatabase.clearRecords(jdbcTemplate);
        List<Integer> firstSizes = datasetSizes(RELEASE_ID);
        BenchmarkFixture.renameRelease(RELEASE, "fixture-bench-v2");

        BenchmarkImportVO second = awaitFinished(service.startImport());

        assertThat(second.getStatus()).isEqualTo(Status.COMPLETED);
        assertThat(second.getReleaseId()).isEqualTo("fixture-bench-v2");
        assertThat(second.getDatasetId()).isNotEqualTo(first.getDatasetId());
        assertThat(count("knowledge_base", "name LIKE 'fixture-bench-v2 · %'")).isEqualTo(5);
        assertThat(datasetSizes("fixture-bench-v2")).isEqualTo(firstSizes);
        assertThat(datasetSizes(RELEASE_ID)).isEqualTo(firstSizes);
    }

    // Scenario: A changed release under an imported id is refused
    @Test
    void aChangedReleaseUnderAnImportedIdIsRefused() throws IOException {
        awaitFinished(service.startImport());
        List<Integer> before = sizes();
        Path manifest = RELEASE.resolve(BenchmarkFixture.MANIFEST);
        Files.writeString(manifest, Files.readString(manifest).replace("\"frozen\"", "\"amended\""));
        BenchmarkFixture.rehash(RELEASE);

        assertThatThrownBy(() -> service.startImport())
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(409))
                .hasMessageContaining("Release fixture-bench-v1 is already imported from a different manifest");
        assertThat(sizes()).isEqualTo(before);
    }

    // Scenario: A second import while one runs
    @Test
    void aSecondImportWhileOneRunsIsRefused() {
        gate = new CountDownLatch(1);
        BenchmarkImportVO running = service.startImport();

        assertThatThrownBy(() -> service.startImport())
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(409))
                .hasMessage("A benchmark import is already running.");
        assertThat(count("benchmark_import", "release_id = 'fixture-bench-v1'")).isEqualTo(1);

        gate.countDown();
        assertThat(awaitFinished(running).getStatus()).isEqualTo(Status.COMPLETED);
    }

    // Scenario: A second import while one runs (one that has just finished does not count)
    @Test
    void anImportMayStartAsSoonAsThePreviousOneIsFinished() {
        afterRun = new CountDownLatch(1);
        BenchmarkImportVO first = awaitFinished(service.startImport());
        assertThat(first.getStatus()).isEqualTo(Status.COMPLETED);

        BenchmarkImportVO second = service.startImport();

        assertThat(second.getStatus()).isEqualTo(Status.RUNNING);
        afterRun.countDown();
        assertThat(awaitFinished(second).getStatus()).isEqualTo(Status.COMPLETED);
    }

    // Scenario: An import interrupted by a restart
    @Test
    void anImportLeftRunningByARestartIsMarkedFailedWhenTheNextStarts() {
        UUID left = jdbcTemplate.queryForObject(
                "INSERT INTO benchmark_import (release_id, status) VALUES ('left-running', 'RUNNING') RETURNING id",
                UUID.class);

        BenchmarkImportVO next = service.startImport();

        BenchmarkImportVO interrupted = service.getImport(left);
        assertThat(interrupted.getStatus()).isEqualTo(Status.FAILED);
        assertThat(interrupted.getReason()).isEqualTo("Interrupted: the backend stopped while the import ran.");
        assertThat(interrupted.getFinishedAt()).isNotNull();
        assertThat(awaitFinished(next).getStatus()).isEqualTo(Status.COMPLETED);
    }

    // Scenario: An unknown import id
    @Test
    void anUnknownImportIdIsNotFound() {
        assertThatThrownBy(() -> service.getImport(UUID.randomUUID()))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(404));
    }

    // Scenario: A changed document is refused (through the service: nothing is created)
    @Test
    void aReleaseThatFailsItsChecksCreatesNothing() throws IOException {
        Path document = RELEASE.resolve("data/knowledge/guides/FX-DOC-006_reporting_damage.md");
        Files.writeString(document, Files.readString(document) + "changed\n");

        assertThatThrownBy(() -> service.startImport())
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(400))
                .hasMessageContaining("data/knowledge/guides/FX-DOC-006_reporting_damage.md does not match");
        assertThat(sizes()).containsOnly(0);
    }

    /** The JSONB column holds the same JSON as {@code expected}, or both are null. */
    private static void assertSameJson(Map<String, Object> row, String column, String expected) throws IOException {
        Object stored = row.get(column);
        if (expected == null) {
            assertThat(stored).as(column).isNull();
        } else {
            assertThat(stored).as(column).isNotNull();
            assertThat(JSON.readTree((String) stored)).as(column).isEqualTo(JSON.readTree(expected));
        }
    }

    private UUID whatHappensNextChunk() {
        return jdbcTemplate.queryForObject("SELECT c.id FROM chunk_bge_m3 c JOIN knowledge_base k ON k.id = c.kb_id "
                + "WHERE k.name = 'fixture-bench-v1 · guides' AND c.title = 'What happens next'", UUID.class);
    }

    private BenchmarkImportVO awaitFinished(BenchmarkImportVO started) {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(60));
        BenchmarkImportVO current = started;
        while (current.getStatus() == Status.RUNNING) {
            assertThat(Instant.now()).as("import still running after 60 s").isBefore(deadline);
            sleep();
            current = service.getImport(UUID.fromString(started.getId()));
        }
        return current;
    }

    private void awaitNoneRunning() {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(60));
        while (count("benchmark_import", "status = 'RUNNING' AND release_id LIKE 'fixture-%'") > 0
                && Instant.now().isBefore(deadline)) {
            sleep();
        }
    }

    /** Knowledge bases, documents, chunks, datasets, cases, corpus rows, and records of every fixture release. */
    private List<Integer> sizes() {
        return List.of(count("knowledge_base", "name LIKE 'fixture-%'"),
                count("document d JOIN knowledge_base k ON k.id = d.kb_id", "k.name LIKE 'fixture-%'"),
                count("chunk_bge_m3 c JOIN knowledge_base k ON k.id = c.kb_id", "k.name LIKE 'fixture-%'"),
                count("eval_dataset", "release_id LIKE 'fixture-%'"),
                count("eval_case c JOIN eval_dataset d ON d.id = c.dataset_id", "d.release_id LIKE 'fixture-%'"),
                count("eval_dataset_kb k JOIN eval_dataset d ON d.id = k.dataset_id", "d.release_id LIKE 'fixture-%'"),
                recordCount());
    }

    private int recordCount() {
        return jdbcTemplate.queryForList("SELECT tablename FROM pg_tables WHERE schemaname = 'payment_platform'", String.class)
                .stream().mapToInt(table -> count("payment_platform." + table, "true")).sum();
    }

    /** Knowledge bases, documents, chunks, and cases of one release's dataset. */
    private List<Integer> datasetSizes(String releaseId) {
        String kbs = "k.name LIKE '" + releaseId + " · %'";
        return List.of(count("knowledge_base k", kbs),
                count("document d JOIN knowledge_base k ON k.id = d.kb_id", kbs),
                count("chunk_bge_m3 c JOIN knowledge_base k ON k.id = c.kb_id", kbs),
                count("eval_case c JOIN eval_dataset d ON d.id = c.dataset_id", "d.release_id = '" + releaseId + "'"));
    }

    private int count(String from, String where) {
        Integer n = jdbcTemplate.queryForObject("SELECT count(*) FROM " + from + " WHERE " + where, Integer.class);
        return n == null ? 0 : n;
    }

    private static void sleep() {
        try {
            Thread.sleep(50);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static Path createDirectory(String prefix) {
        try {
            return Files.createTempDirectory(prefix);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void deleteRecursively(Path root) {
        if (!Files.exists(root)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(root)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(path);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
