package com.thinkxecai.service.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.common.JsonText;
import com.thinkxecai.datatool.DataTool;
import com.thinkxecai.datatool.DataToolPackRegistry;
import com.thinkxecai.evaluation.scoring.AnswerScorer;
import com.thinkxecai.exception.BizException;
import com.thinkxecai.mapper.EvalDatasetMapper;
import com.thinkxecai.mapper.EvalRunMapper;
import com.thinkxecai.mapper.EvalScoringMapper;
import com.thinkxecai.model.entity.EvalDatasetKbEntity;
import com.thinkxecai.model.entity.EvalRunEntity;
import com.thinkxecai.model.entity.EvalScoringEntity;
import com.thinkxecai.model.vo.EvalRunAgentVO;
import com.thinkxecai.rag.mode.AgenticRag;
import jakarta.annotation.Nullable;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Finds a scoring, builds what its judges are shown, and writes and reads its stored JSON, for both the scoring's
 * start and resume and the reading and settling of its verdicts (ADR 107).
 */
final class ScoringPlans {

    private final EvalScoringMapper scoringMapper;
    private final EvalRunMapper runMapper;
    private final EvalDatasetMapper datasetMapper;
    private final DataToolPackRegistry packs;
    private final ObjectMapper objectMapper;
    private final String supportCorpus;

    ScoringPlans(EvalScoringMapper scoringMapper, EvalRunMapper runMapper, EvalDatasetMapper datasetMapper,
                 DataToolPackRegistry packs, ObjectMapper objectMapper, String supportCorpus) {
        this.scoringMapper = scoringMapper;
        this.runMapper = runMapper;
        this.datasetMapper = datasetMapper;
        this.packs = packs;
        this.objectMapper = objectMapper;
        this.supportCorpus = supportCorpus;
    }

    /** What a scoring's judges are shown reads: its run's knowledge bases and data tools. */
    AnswerScorer.Plan plan(EvalScoringEntity scoring) {
        EvalRunEntity run = runMapper.selectById(scoring.getRunId());
        return plan(scoring.getId(), run, agent(run), null);
    }

    AnswerScorer.Plan plan(UUID scoringId, EvalRunEntity run, EvalRunAgentVO agent, @Nullable Set<UUID> supportKbs) {
        Map<UUID, String> searchTools = new LinkedHashMap<>();
        for (EvalDatasetKbEntity kb : datasetMapper.listKbs(run.getDatasetId())) {
            searchTools.put(kb.getKbId(), kb.getToolName());
        }
        List<DataTool> tools = packs.list().stream()
                .filter(pack -> agent.toolPacks().contains(pack.name()))
                .flatMap(pack -> pack.tools().stream())
                .toList();
        return new AnswerScorer.Plan(scoringId, run.getId(), searchTools, supportKbs, tools,
                !AgenticRag.NAME.equals(agent.ragMode()));
    }

    /** The support cases' knowledge bases in the run's dataset; null when the setting is empty. */
    @Nullable
    Set<UUID> supportKbs(EvalRunEntity run) {
        if (supportCorpus.isEmpty()) {
            return null;
        }
        Set<UUID> kbs = new LinkedHashSet<>();
        for (EvalDatasetKbEntity kb : datasetMapper.listKbs(run.getDatasetId())) {
            if (kb.getCorpus().equals(supportCorpus)) {
                kbs.add(kb.getKbId());
            }
        }
        if (kbs.isEmpty()) {
            throw new BizException(400, EvalScoringFacadeServiceImpl.SUPPORT_CORPUS + " names no corpus of the run's "
                    + "dataset; correct it, or leave it empty to score without the support-case flag.");
        }
        return kbs;
    }

    EvalRunAgentVO agent(EvalRunEntity run) {
        return read(run.getAgent(), new TypeReference<EvalRunAgentVO>() { });
    }

    EvalScoringEntity find(UUID scoringId) {
        EvalScoringEntity scoring = scoringMapper.selectById(scoringId);
        if (scoring == null) {
            throw new BizException(404, "Scoring not found: " + scoringId);
        }
        return scoring;
    }

    /** {@code value} as JSON text; null stays null, so a column is left empty rather than holding JSON null. */
    @Nullable
    String json(@Nullable Object value) {
        return JsonText.writeOrNull(objectMapper, value, null);
    }

    <T> T read(String json, TypeReference<T> type) {
        return JsonText.read(objectMapper, json, type, "Stored JSON could not be read");
    }

}
