package com.thinkxecai.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.exception.BizException;
import com.thinkxecai.mapper.EvalCaseMapper;
import com.thinkxecai.mapper.EvalDatasetMapper;
import com.thinkxecai.model.AlignmentStatus;
import com.thinkxecai.model.CaseSplit;
import com.thinkxecai.model.DatasetSource;
import com.thinkxecai.model.QuestionType;
import com.thinkxecai.model.entity.EvalCaseEntity;
import com.thinkxecai.model.entity.EvalCaseSummaryEntity;
import com.thinkxecai.model.entity.EvalDatasetKbNameEntity;
import com.thinkxecai.model.entity.EvalDatasetSummaryEntity;
import com.thinkxecai.model.vo.ChunkRefVO;
import com.thinkxecai.model.vo.EvalCaseSummaryVO;
import com.thinkxecai.model.vo.EvalCaseVO;
import com.thinkxecai.model.vo.EvalCaseVO.EvidenceVO;
import com.thinkxecai.model.vo.EvalDatasetVO;
import com.thinkxecai.model.vo.EvalDatasetVO.DatasetKbVO;
import com.thinkxecai.service.EvalDatasetFacadeService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/** Reads datasets and cases as stored; nothing here changes them. */
@Service
@RequiredArgsConstructor
public class EvalDatasetFacadeServiceImpl implements EvalDatasetFacadeService {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final EvalDatasetMapper datasetMapper;
    private final EvalCaseMapper caseMapper;
    private final ChunkNames chunkNames;

    @Override
    public List<EvalDatasetVO> listDatasets() {
        Map<UUID, List<DatasetKbVO>> kbs = datasetMapper.listKbNames(null).stream()
                .collect(Collectors.groupingBy(EvalDatasetKbNameEntity::getDatasetId,
                        Collectors.mapping(EvalDatasetFacadeServiceImpl::kb, Collectors.toList())));
        return datasetMapper.listSummaries().stream()
                .map(dataset -> toVO(dataset, kbs.getOrDefault(dataset.getId(), List.of())))
                .toList();
    }

    @Override
    public EvalDatasetVO getDataset(UUID datasetId) {
        EvalDatasetSummaryEntity dataset = datasetMapper.selectSummary(datasetId);
        if (dataset == null) {
            throw notFound(datasetId);
        }
        return toVO(dataset, datasetMapper.listKbNames(datasetId).stream().map(EvalDatasetFacadeServiceImpl::kb)
                .toList());
    }

    @Override
    public List<EvalCaseSummaryVO> listCases(UUID datasetId, List<QuestionType> questionTypes,
                                             List<CaseSplit> splits, List<Integer> difficulties) {
        requireNotEmpty("questionTypes", questionTypes);
        requireNotEmpty("splits", splits);
        requireNotEmpty("difficulties", difficulties);
        if (difficulties != null && difficulties.stream().anyMatch(d -> d == null || d < 1 || d > 5)) {
            throw new BizException(400, "difficulties: each must be from 1 to 5");
        }
        if (datasetMapper.selectById(datasetId) == null) {
            throw notFound(datasetId);
        }
        return caseMapper.listSummaries(datasetId, names(questionTypes), names(splits), difficulties).stream()
                .map(EvalDatasetFacadeServiceImpl::toVO)
                .toList();
    }

    @Override
    public EvalCaseVO getCase(UUID caseId) {
        EvalCaseEntity evalCase = caseMapper.selectById(caseId);
        if (evalCase == null) {
            throw new BizException(404, "Evaluation case not found: " + caseId);
        }
        JsonNode documents = read(evalCase.getExpectedEvidence()).path("documents");
        List<UUID> chunkIds = new ArrayList<>();
        for (JsonNode piece : documents) {
            String chunkId = piece.path("chunkId").textValue();
            if (chunkId != null) {
                chunkIds.add(UUID.fromString(chunkId));
            }
        }
        Map<UUID, ChunkRefVO> chunks = chunkNames.byId(chunkIds);
        List<EvidenceVO> evidence = new ArrayList<>();
        for (JsonNode piece : documents) {
            String chunkId = piece.path("chunkId").textValue();
            evidence.add(new EvidenceVO(piece.path("evidenceId").asText(), piece.path("docId").asText(),
                    piece.path("section").asText(), chunkId == null ? null : chunks.get(UUID.fromString(chunkId)),
                    piece.path("reason").textValue()));
        }
        return new EvalCaseVO(evalCase.getId().toString(), evalCase.getDatasetId().toString(),
                evalCase.getExternalId(), evalCase.getQuestion(), QuestionType.valueOf(evalCase.getQuestionType()),
                evalCase.getDifficulty(), CaseSplit.valueOf(evalCase.getSplit()),
                DatasetSource.valueOf(evalCase.getSource()), AlignmentStatus.valueOf(evalCase.getAlignmentStatus()),
                evalCase.getAsOf() == null ? null
                        : evalCase.getAsOf().withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime(),
                evalCase.getApiVersionContext(), evalCase.getReferenceAnswer(), evidence);
    }

    /** A given filter lists at least one value, and none empty: {@code ?splits=} binds an empty value as null. */
    private static void requireNotEmpty(String field, List<?> values) {
        if (values != null && values.isEmpty()) {
            throw new BizException(400, field + ": must list at least one value when given");
        }
        if (values != null && values.stream().anyMatch(Objects::isNull)) {
            throw new BizException(400, field + ": must not contain an empty value");
        }
    }

    private static List<String> names(List<? extends Enum<?>> values) {
        return values == null ? null : values.stream().map(Enum::name).toList();
    }

    private static BizException notFound(UUID datasetId) {
        return new BizException(404, "Evaluation dataset not found: " + datasetId);
    }

    private static DatasetKbVO kb(EvalDatasetKbNameEntity row) {
        return new DatasetKbVO(row.getKbId().toString(), row.getKbName());
    }

    private static EvalDatasetVO toVO(EvalDatasetSummaryEntity dataset, List<DatasetKbVO> kbs) {
        return new EvalDatasetVO(dataset.getId().toString(), dataset.getName(),
                DatasetSource.valueOf(dataset.getSource()), dataset.getReleaseId(), dataset.getManifestSha256(),
                dataset.getCreatedAt(), kbs, dataset.getCases(), dataset.getAlignedCases(),
                dataset.getPartialCases());
    }

    private static EvalCaseSummaryVO toVO(EvalCaseSummaryEntity row) {
        return new EvalCaseSummaryVO(row.getId().toString(), row.getExternalId(), row.getQuestion(),
                QuestionType.valueOf(row.getQuestionType()), row.getDifficulty(), CaseSplit.valueOf(row.getSplit()),
                DatasetSource.valueOf(row.getSource()), AlignmentStatus.valueOf(row.getAlignmentStatus()),
                row.getDocumentEvidence(), row.getAlignedEvidence());
    }

    private static JsonNode read(String json) {
        try {
            return JSON.readTree(json);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("A stored case's evidence could not be read", e);
        }
    }
}
