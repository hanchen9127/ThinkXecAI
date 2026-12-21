package com.thinkxecai.evaluation;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.common.FailureReason;
import com.thinkxecai.evaluation.metric.RetrievalMetric;
import com.thinkxecai.mapper.ChunkMapper;
import com.thinkxecai.mapper.EvalDatasetMapper;
import com.thinkxecai.mapper.EvalResultMapper;
import com.thinkxecai.mapper.EvalRunMapper;
import com.thinkxecai.model.entity.EvalCaseEntity;
import com.thinkxecai.model.entity.EvalResultEntity;
import com.thinkxecai.model.vo.KbChunkCountVO;
import com.thinkxecai.rag.embedding.EmbeddingIdentity;
import com.thinkxecai.rag.embedding.EmbeddingIdentitySource;
import com.thinkxecai.rag.retrieval.MetadataFilter;
import com.thinkxecai.rag.retrieval.RetrievalRequest;
import com.thinkxecai.rag.retrieval.RetrievalStrategyRegistry;
import com.thinkxecai.rag.retrieval.RetrievedChunk;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * Runs one retrieval-only evaluation (ADR 079), on the run executor's thread. It first rebuilds the keyword index, so
 * sections no longer stored do not change the rankings (ADR 089), and records what the run measures with (the
 * embedding identity and each knowledge base's chunk count). Then it takes the chosen cases one at a time: each
 * strategy retrieves the question once, at the largest k, over every knowledge base of the dataset with no metadata
 * filter, and every metric is computed at every k from that one ranking. A case's results and its count are stored
 * together. The first failing case fails the run; a stop ends it before the next case.
 * <p>
 * No chat model is called and nothing is logged as a chat's retrieval: the strategies are called directly. The
 * search runs no transaction of the runner's, as the agent runtime's retrieval does.
 */
@Slf4j
@Component
public class EvalRunner {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final RetrievalStrategyRegistry strategies;
    private final List<RetrievalMetric> metrics;
    private final EmbeddingIdentitySource identitySource;
    private final EvalRunMapper runMapper;
    private final EvalResultMapper resultMapper;
    private final EvalDatasetMapper datasetMapper;
    private final ChunkMapper chunkMapper;
    private final TransactionTemplate transaction;

    /**
     * What a run takes, decided when it was started.
     *
     * @param kbIds      every knowledge base of the dataset
     * @param cases      the chosen cases, by external id
     * @param agentId    the agent of an Agentic run (ADR 097); null for a retrieval run
     * @param strategies registered strategy names, in the request's order
     * @param kValues    distinct, ascending
     */
    public record Plan(UUID runId, UUID datasetId, List<UUID> kbIds, List<EvalCaseEntity> cases,
                       UUID agentId, List<String> strategies, List<Integer> kValues) {
    }

    public EvalRunner(RetrievalStrategyRegistry strategies, List<RetrievalMetric> metrics,
                      EmbeddingIdentitySource identitySource, EvalRunMapper runMapper, EvalResultMapper resultMapper,
                      EvalDatasetMapper datasetMapper, ChunkMapper chunkMapper,
                      PlatformTransactionManager transactionManager) {
        this.strategies = strategies;
        this.metrics = metrics;
        this.identitySource = identitySource;
        this.runMapper = runMapper;
        this.resultMapper = resultMapper;
        this.datasetMapper = datasetMapper;
        this.chunkMapper = chunkMapper;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    /** Runs the plan to its end: COMPLETED, FAILED with the reason, or STOPPED once {@code stopRequested} says so. */
    public void run(Plan plan, BooleanSupplier stopRequested) {
        UUID runId = plan.runId();
        if (plan.agentId() != null) {
            runMapper.fail(runId, "Agentic cases cannot be run yet.");
            return;
        }
        try {
            transaction.executeWithoutResult(status -> chunkMapper.rebuildKeywordIndex());
        } catch (RuntimeException e) {
            log.warn("Evaluation run {} failed while rebuilding the keyword index", runId, e);
            runMapper.fail(runId, "Failed while rebuilding the keyword index: " + FailureReason.of(e));
            return;
        }
        try {
            EmbeddingIdentity identity = identitySource.current();
            List<KbChunkCountVO> counts = datasetMapper.listKbChunkCounts(plan.datasetId()).stream()
                    .map(kb -> new KbChunkCountVO(kb.getKbId().toString(), kb.getKbName(), kb.getChunks()))
                    .toList();
            runMapper.recordInputs(runId, json(identity), json(counts));
        } catch (RuntimeException e) {
            log.warn("Evaluation run {} failed while reading the embedding identity and chunk counts", runId, e);
            runMapper.fail(runId, "Failed while reading the embedding identity and chunk counts: "
                    + FailureReason.of(e));
            return;
        }
        int largestK = Collections.max(plan.kValues());
        for (EvalCaseEntity evalCase : plan.cases()) {
            if (stopRequested.getAsBoolean()) {
                runMapper.stop(runId);
                return;
            }
            try {
                List<EvalResultEntity> results = results(plan, evalCase, largestK);
                transaction.executeWithoutResult(status -> {
                    results.forEach(resultMapper::insert);
                    runMapper.countCaseDone(runId);
                });
            } catch (RuntimeException e) {
                log.warn("Evaluation run {} failed at case {}", runId, evalCase.getExternalId(), e);
                runMapper.fail(runId, "Case " + evalCase.getExternalId() + ": " + FailureReason.of(e));
                return;
            }
        }
        runMapper.complete(runId);
    }

    private List<EvalResultEntity> results(Plan plan, EvalCaseEntity evalCase, int largestK) {
        Set<UUID> relevant = relevant(evalCase);
        List<EvalResultEntity> results = new ArrayList<>(plan.strategies().size());
        for (String name : plan.strategies()) {
            List<UUID> ranked = strategies.get(name)
                    .retrieve(new RetrievalRequest(evalCase.getQuestion(), plan.kbIds(), MetadataFilter.NONE, largestK))
                    .stream().map(RetrievedChunk::chunkId).toList();
            results.add(EvalResultEntity.builder()
                    .runId(plan.runId()).caseId(evalCase.getId()).strategy(name)
                    .retrieved(json(ranked)).relevant(json(relevant))
                    .metrics(relevant.isEmpty() ? null : json(scores(ranked, relevant, plan.kValues())))
                    .build());
        }
        return results;
    }

    /** {@code {"<k>": {"<metric>": value}}}, every metric at every k from the one ranking. */
    private Map<String, Map<String, Double>> scores(List<UUID> ranked, Set<UUID> relevant, List<Integer> kValues) {
        Map<String, Map<String, Double>> byK = new LinkedHashMap<>();
        for (int k : kValues) {
            Map<String, Double> values = new LinkedHashMap<>();
            for (RetrievalMetric metric : metrics) {
                values.put(metric.name(), metric.score(ranked, relevant, k));
            }
            byK.put(Integer.toString(k), values);
        }
        return byK;
    }

    /** The chunks the case's document evidence aligned to, in evidence order; unaligned evidence has none. */
    private static Set<UUID> relevant(EvalCaseEntity evalCase) {
        Set<UUID> relevant = new LinkedHashSet<>();
        try {
            for (JsonNode document : JSON.readTree(evalCase.getExpectedEvidence()).path("documents")) {
                JsonNode chunkId = document.path("chunkId");
                if (chunkId.isTextual()) {
                    relevant.add(UUID.fromString(chunkId.asText()));
                }
            }
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("The stored evidence of case " + evalCase.getExternalId()
                    + " could not be read", e);
        }
        return relevant;
    }

    private static String json(Object value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

}
