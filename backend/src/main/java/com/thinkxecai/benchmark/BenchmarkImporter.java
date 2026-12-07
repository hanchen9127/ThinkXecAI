package com.thinkxecai.benchmark;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.benchmark.EvidenceAligner.DocumentEvidence;
import com.thinkxecai.benchmark.EvidenceAligner.ExpectedEvidence;
import com.thinkxecai.exception.BizException;
import com.thinkxecai.mapper.BenchmarkImportMapper;
import com.thinkxecai.mapper.ChunkMapper;
import com.thinkxecai.mapper.DocumentMapper;
import com.thinkxecai.mapper.EvalCaseMapper;
import com.thinkxecai.mapper.EvalDatasetMapper;
import com.thinkxecai.mapper.KnowledgeBaseMapper;
import com.thinkxecai.model.entity.EvalCaseEntity;
import com.thinkxecai.model.entity.EvalDatasetEntity;
import com.thinkxecai.model.entity.EvalDatasetKbEntity;
import com.thinkxecai.model.entity.KnowledgeBaseEntity;
import com.thinkxecai.model.vo.BenchmarkImportReportVO;
import com.thinkxecai.model.vo.UnalignedEvidenceVO;
import com.thinkxecai.service.DocumentFacadeService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.ResourceAccessException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Runs one benchmark import after its release was checked (ADR 077): finds or creates the dataset and one knowledge
 * base per corpus, uploads each document through the normal upload path unless its {@code doc_id} is already there,
 * stores each case unless it is already there, aligns every case's document evidence, and stores the report.
 * Everything finished stays when a step fails, and the import is marked FAILED with a reason the caller may see;
 * the next import of the same release continues from what is stored.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BenchmarkImporter {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final BenchmarkImportMapper importMapper;
    private final EvalDatasetMapper datasetMapper;
    private final EvalCaseMapper caseMapper;
    private final KnowledgeBaseMapper knowledgeBaseMapper;
    private final DocumentMapper documentMapper;
    private final ChunkMapper chunkMapper;
    private final DocumentFacadeService documentFacadeService;
    private final TransactionTemplate transactionTemplate;

    /** Never throws: the outcome is stored on the import. */
    public void run(UUID importId, Release release) {
        String step = "preparing the dataset";
        try {
            EvalDatasetEntity dataset = dataset(release);
            importMapper.updateDataset(importId, dataset.getId());

            Map<String, UUID> kbByCorpus = new HashMap<>();
            for (Release.Corpus corpus : release.corpora()) {
                step = "creating the knowledge base of " + corpus.name();
                UUID kbId = knowledgeBase(dataset, corpus);
                kbByCorpus.put(corpus.name(), kbId);
                for (Release.Document document : corpus.documents()) {
                    step = "uploading " + document.path();
                    upload(kbId, document);
                }
            }

            step = "storing the cases";
            EvidenceAligner.Chunks chunks = (corpus, docId, title) -> {
                UUID kbId = kbByCorpus.get(corpus);
                if (kbId == null || !documentMapper.existsByDocId(kbId, docId)) {
                    return Optional.empty();
                }
                return Optional.of(chunkMapper.selectIdsByDocIdAndTitle(kbId, docId, title));
            };
            Map<String, ExpectedEvidence> aligned = new LinkedHashMap<>();
            for (BenchmarkCase benchmarkCase : release.cases()) {
                ExpectedEvidence evidence = EvidenceAligner.align(benchmarkCase, release.chunkIndex(), chunks);
                aligned.put(benchmarkCase.externalId(), evidence);
                caseMapper.insertIfAbsent(toEntity(dataset.getId(), benchmarkCase, evidence));
            }
            // Cases stored by an earlier import get the alignment against the chunks stored now.
            for (EvalCaseEntity stored : caseMapper.listByDatasetId(dataset.getId())) {
                ExpectedEvidence evidence = aligned.get(stored.getExternalId());
                if (evidence != null) {
                    caseMapper.updateAlignment(stored.getId(), json(evidence), evidence.alignmentStatus());
                }
            }

            step = "storing the report";
            importMapper.complete(importId, json(report(release, aligned)));
        } catch (RuntimeException e) {
            String reason = "Failed while " + step + ": " + cause(e);
            log.warn("Benchmark import {} failed while {}", importId, step, e);
            importMapper.fail(importId, reason);
        }
    }

    private EvalDatasetEntity dataset(Release release) {
        EvalDatasetEntity existing = datasetMapper.selectByReleaseId(release.releaseId());
        if (existing != null) {
            return existing;
        }
        EvalDatasetEntity dataset = EvalDatasetEntity.builder().name(release.releaseId()).source("BENCHMARK")
                .releaseId(release.releaseId()).manifestSha256(release.manifestSha256()).build();
        datasetMapper.insert(dataset);
        return dataset;
    }

    /** The corpus's knowledge base: the one recorded for the dataset, or a new one recorded with its tool name. */
    private UUID knowledgeBase(EvalDatasetEntity dataset, Release.Corpus corpus) {
        for (EvalDatasetKbEntity row : datasetMapper.listKbs(dataset.getId())) {
            if (row.getCorpus().equals(corpus.name())) {
                return row.getKbId();
            }
        }
        return transactionTemplate.execute(status -> {
            KnowledgeBaseEntity kb = KnowledgeBaseEntity.builder()
                    .name(release(dataset) + " · " + corpus.name())
                    .description("Imported from benchmark release " + release(dataset) + ".")
                    .build();
            knowledgeBaseMapper.insert(kb);
            datasetMapper.insertKb(new EvalDatasetKbEntity(dataset.getId(), corpus.name(), kb.getId(), corpus.toolName()));
            return kb.getId();
        });
    }

    /** Uploads the document unless its doc_id is already in the knowledge base (stored by an earlier import). */
    private void upload(UUID kbId, Release.Document document) {
        if (documentMapper.existsByDocId(kbId, document.docId())) {
            return;
        }
        documentFacadeService.uploadDocument(kbId, document.fileName(), document.content());
    }

    private static EvalCaseEntity toEntity(UUID datasetId, BenchmarkCase c, ExpectedEvidence evidence) {
        return EvalCaseEntity.builder()
                .datasetId(datasetId).externalId(c.externalId()).question(c.question())
                .questionType(c.questionType()).difficulty(c.difficulty()).split(c.split()).asOf(c.asOf())
                .apiVersionContext(c.apiVersionContext()).referenceAnswer(c.referenceAnswer())
                .requiredAssertions(c.requiredAssertions()).negativeAssertions(c.negativeAssertions())
                .expectedEvidence(json(evidence)).requiredTools(c.requiredTools()).expectedHops(c.expectedHops())
                .forbiddenShortcuts(c.forbiddenShortcuts()).conversation(c.conversation())
                .alignmentStatus(evidence.alignmentStatus()).source("BENCHMARK").sourceRecord(c.sourceRecord())
                .build();
    }

    private static BenchmarkImportReportVO report(Release release, Map<String, ExpectedEvidence> aligned) {
        List<UnalignedEvidenceVO> unaligned = new ArrayList<>();
        int alignedCases = 0;
        for (Map.Entry<String, ExpectedEvidence> entry : aligned.entrySet()) {
            if (entry.getValue().aligned()) {
                alignedCases++;
            }
            for (DocumentEvidence evidence : entry.getValue().documents()) {
                if (evidence.reason() != null) {
                    unaligned.add(new UnalignedEvidenceVO(entry.getKey(), evidence.evidenceId(), evidence.reason()));
                }
            }
        }
        return BenchmarkImportReportVO.builder()
                .knowledgeBases(release.corpora().size())
                .documents(release.corpora().stream().mapToInt(corpus -> corpus.documents().size()).sum())
                .cases(aligned.size()).alignedCases(alignedCases).partialCases(aligned.size() - alignedCases)
                .unaligned(unaligned)
                .build();
    }

    /** A reason the caller may see: a client error's own message, otherwise only what kind of failure it was. */
    private static String cause(RuntimeException e) {
        if (e instanceof BizException biz && biz.getCode() != null) {
            return biz.getMessage();
        }
        if (e instanceof ResourceAccessException) {
            return "a service did not answer (is the embedding model running?)";
        }
        return "an unexpected error; see the backend log";
    }

    private static String release(EvalDatasetEntity dataset) {
        return dataset.getReleaseId();
    }

    private static String json(Object value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
