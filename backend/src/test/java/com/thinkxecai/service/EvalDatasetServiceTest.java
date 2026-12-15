package com.thinkxecai.service;

import com.thinkxecai.exception.BizException;
import com.thinkxecai.model.AlignmentStatus;
import com.thinkxecai.model.CaseSplit;
import com.thinkxecai.model.DatasetSource;
import com.thinkxecai.model.QuestionType;
import com.thinkxecai.model.vo.ChunkRefVO;
import com.thinkxecai.model.vo.EvalCaseSummaryVO;
import com.thinkxecai.model.vo.EvalCaseVO;
import com.thinkxecai.model.vo.EvalCaseVO.EvidenceVO;
import com.thinkxecai.model.vo.EvalDatasetVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Reading datasets, their cases, and their runs as stored (spec evaluation). */
class EvalDatasetServiceTest extends ServiceTestSupport {

    @Autowired
    private EvalDatasetFacadeService datasets;

    @Autowired
    private EvalRunFacadeService runs;

    private UUID dataset;
    private UUID kb;
    private UUID aligned;
    private UUID partial;
    private UUID chunk;

    /**
     * A dataset with one knowledge base and two cases: Q-1 aligned to one stored chunk, Q-2 with one piece aligned to
     * a chunk and one that did not align.
     */
    @BeforeEach
    void datasetWithCases() {
        dataset = jdbcTemplate.queryForObject("""
                INSERT INTO eval_dataset (name, source, release_id, manifest_sha256)
                VALUES ('release-a', 'BENCHMARK', 'release-a', 'sha-a') RETURNING id""", UUID.class);
        kb = insertKnowledgeBase("release-a · policies");
        jdbcTemplate.update("INSERT INTO eval_dataset_kb (dataset_id, corpus, kb_id, tool_name) VALUES (?, 'policies', ?, 't')",
                dataset, kb);
        UUID document = insertDocument(kb, "deposits.md");
        chunk = jdbcTemplate.queryForObject("""
                INSERT INTO chunk_bge_m3 (kb_id, doc_id, title, content) VALUES (?, ?, 'Deposit refunds', 'text')
                RETURNING id""", UUID.class, kb, document);
        aligned = insertCase("Q-1", "SIMPLE_RETRIEVAL", "DEV", 1, "ALIGNED", """
                {"documents": [{"evidenceId": "E-1", "docId": "D-1", "section": "Deposit refunds", "chunkId": "%s",
                                "reason": null}], "records": []}""".formatted(chunk));
        partial = insertCase("Q-2", "MULTI_HOP", "TEST", 3, "PARTIAL", """
                {"documents": [{"evidenceId": "E-2", "docId": "D-1", "section": "Damage photos", "chunkId": null,
                                "reason": "NO_CHUNK_WITH_HEADING"},
                               {"evidenceId": "E-3", "docId": "D-1", "section": "Deposit refunds", "chunkId": "%s",
                                "reason": null}], "records": ["sql:x"]}""".formatted(chunk));
        jdbcTemplate.update("UPDATE eval_case SET as_of = '2026-04-15T19:30:00+10:00', reference_answer = 'Two.' "
                + "WHERE id = ?", partial);
    }

    // Scenario: The imported fixture is listed (the dataset's knowledge bases and counts as the API gives them)
    @Test
    void aDatasetIsReadWithItsKnowledgeBasesAndCounts() {
        EvalDatasetVO read = datasets.getDataset(dataset);

        assertThat(read.source()).isEqualTo(DatasetSource.BENCHMARK);
        assertThat(read.releaseId()).isEqualTo("release-a");
        assertThat(read.knowledgeBases()).singleElement()
                .isEqualTo(new EvalDatasetVO.DatasetKbVO(kb.toString(), "release-a · policies"));
        assertThat(read.cases()).isEqualTo(2);
        assertThat(read.alignedCases()).isEqualTo(1);
        assertThat(read.partialCases()).isEqualTo(1);
        assertThat(datasets.listDatasets()).filteredOn(d -> d.id().equals(dataset.toString())).singleElement()
                .isEqualTo(read);
    }

    // Scenario: An unknown dataset
    @Test
    void anUnknownDatasetIsNotFound() {
        UUID unknown = UUID.randomUUID();

        assertThatThrownBy(() -> datasets.getDataset(unknown)).isInstanceOf(BizException.class)
                .hasFieldOrPropertyWithValue("code", 404);
        assertThatThrownBy(() -> datasets.listCases(unknown, null, null, null)).isInstanceOf(BizException.class)
                .hasFieldOrPropertyWithValue("code", 404);
        assertThatThrownBy(() -> runs.listRuns(unknown)).isInstanceOf(BizException.class)
                .hasFieldOrPropertyWithValue("code", 404);
        assertThatThrownBy(() -> datasets.getCase(unknown)).isInstanceOf(BizException.class)
                .hasFieldOrPropertyWithValue("code", 404);
    }

    // Scenario: Filtering by split and type
    @Test
    void casesAreListedByTheirFilters() {
        assertThat(datasets.listCases(dataset, List.of(QuestionType.MULTI_HOP), List.of(CaseSplit.TEST), List.of(3)))
                .singleElement().isEqualTo(new EvalCaseSummaryVO(partial.toString(), "Q-2", "q Q-2",
                        QuestionType.MULTI_HOP, 3, CaseSplit.TEST, DatasetSource.BENCHMARK, AlignmentStatus.PARTIAL,
                        2, 1));
        assertThat(datasets.listCases(dataset, null, List.of(CaseSplit.DEV), null))
                .extracting(EvalCaseSummaryVO::id).containsExactly(aligned.toString());
        assertThat(datasets.listCases(dataset, null, null, null)).hasSize(2);
    }

    // Scenario: A difficulty out of range (and an empty filter)
    @Test
    void aDifficultyOutOfRangeOrAnEmptyFilterIsRefusedNamingTheFilter() {
        assertThatThrownBy(() -> datasets.listCases(dataset, null, null, List.of(6)))
                .isInstanceOf(BizException.class).hasFieldOrPropertyWithValue("code", 400)
                .hasMessageStartingWith("difficulties:");
        assertThatThrownBy(() -> datasets.listCases(dataset, null, null, List.of(0)))
                .hasMessageStartingWith("difficulties:");
        assertThatThrownBy(() -> datasets.listCases(dataset, List.of(), null, null))
                .isInstanceOf(BizException.class).hasFieldOrPropertyWithValue("code", 400)
                .hasMessageStartingWith("questionTypes:");
        assertThatThrownBy(() -> datasets.listCases(dataset, null, Arrays.asList(CaseSplit.DEV, null), null))
                .isInstanceOf(BizException.class).hasFieldOrPropertyWithValue("code", 400)
                .hasMessage("splits: must not contain an empty value");
        assertThatThrownBy(() -> datasets.listCases(dataset, Arrays.asList(QuestionType.MULTI_HOP, null), null, null))
                .isInstanceOf(BizException.class).hasFieldOrPropertyWithValue("code", 400)
                .hasMessage("questionTypes: must not contain an empty value");
    }

    // Scenario: A partial case shows why
    @Test
    void aCaseIsReadWithEachPieceOfEvidenceAndTheChunkItAlignedTo() {
        EvalCaseVO read = datasets.getCase(partial);

        assertThat(read.externalId()).isEqualTo("Q-2");
        assertThat(read.datasetId()).isEqualTo(dataset.toString());
        assertThat(read.alignmentStatus()).isEqualTo(AlignmentStatus.PARTIAL);
        assertThat(read.asOf()).isEqualTo(LocalDateTime.of(2026, 4, 15, 9, 30));
        assertThat(read.referenceAnswer()).isEqualTo("Two.");
        assertThat(read.documents()).containsExactly(
                new EvidenceVO("E-2", "D-1", "Damage photos", null, "NO_CHUNK_WITH_HEADING"),
                new EvidenceVO("E-3", "D-1", "Deposit refunds",
                        new ChunkRefVO(chunk.toString(), "Deposit refunds", "deposits.md", "release-a · policies"),
                        null));
    }

    @Test
    void anAlignedChunkNoLongerStoredKeepsItsIdWithoutNames() {
        jdbcTemplate.update("DELETE FROM chunk_bge_m3 WHERE id = ?", chunk);

        assertThat(datasets.getCase(aligned).documents()).singleElement()
                .extracting(EvidenceVO::chunk).isEqualTo(new ChunkRefVO(chunk.toString(), null, null, null));
    }

    // Scenario: Today's strategies
    @Test
    void theRegisteredStrategiesAreListed() {
        assertThat(runs.listStrategies()).containsExactly("hybrid", "naive");
    }

    private UUID insertCase(String externalId, String type, String split, int difficulty, String alignment,
                            String evidence) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO eval_case (dataset_id, external_id, question, question_type, difficulty, split,
                                       alignment_status, source, expected_evidence)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'BENCHMARK', ?::jsonb) RETURNING id""", UUID.class,
                dataset, externalId, "q " + externalId, type, difficulty, split, alignment, evidence);
    }
}
