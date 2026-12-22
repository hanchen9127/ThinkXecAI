package com.thinkxecai.evaluation;

import com.thinkxecai.agent.RunClockFactory;
import com.thinkxecai.agent.tool.RunClock;
import com.thinkxecai.common.FailureReason;
import com.thinkxecai.mapper.ChunkMapper;
import com.thinkxecai.mapper.EvalDatasetMapper;
import com.thinkxecai.mapper.EvalResultMapper;
import com.thinkxecai.mapper.EvalRunMapper;
import com.thinkxecai.evaluation.conversation.UserKeywords;
import com.thinkxecai.model.entity.EvalCaseEntity;
import jakarta.annotation.Nullable;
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
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * Runs one evaluation, on the run executor's thread. It first rebuilds the keyword index, so sections no longer stored
 * do not change the rankings (ADR 089), and records what the run measures with (the embedding identity and each
 * knowledge base's chunk count). Then it takes the chosen cases one at a time, and stores each case's results and its
 * count together. A stop ends the run before the next case.
 * <p>
 * In a retrieval run (ADR 079) each strategy retrieves the question once, at the largest k, over every knowledge base
 * of the dataset with no metadata filter, and every metric is computed at every k from that one ranking. No chat model
 * is called and nothing is logged as a chat's retrieval: the strategies are called directly. The search runs no
 * transaction of the runner's, as the agent runtime's retrieval does. The first failing case fails the run.
 * <p>
 * In an agent run (ADR 097, ADR 100) the {@link AgentCaseRunner} asks each case of the agent, as many times as the
 * run's repeats, each case's repeats in order. A stop also ends the case that is running, and a case whose agent run
 * fails is stored as failed, and the run goes on.
 */
@Slf4j
@Component
public class EvalRunner {

    private final RetrievalStrategyRegistry strategies;
    private final RankingScorer scorer;
    private final AgentCaseRunner agentCases;
    private final RunClockFactory runClocks;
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
     * @param agentId    the agent of an agent run (ADR 097); null for a retrieval run
     * @param strategies registered strategy names, in the request's order; the agent's mode's name for an agent run
     * @param kValues    distinct, ascending
     * @param repeats    how many times each case is asked (ADR 100); 1 for a retrieval run
     * @param userKeywords what the simulated user listens for (ADR 100 §4); null when no chosen case holds facts back
     */
    public record Plan(UUID runId, UUID datasetId, List<UUID> kbIds, List<EvalCaseEntity> cases,
                       UUID agentId, List<String> strategies, List<Integer> kValues, int repeats,
                       @Nullable UserKeywords userKeywords) {
    }

    public EvalRunner(RetrievalStrategyRegistry strategies, RankingScorer scorer,
                      AgentCaseRunner agentCases, RunClockFactory runClocks,
                      EmbeddingIdentitySource identitySource, EvalRunMapper runMapper, EvalResultMapper resultMapper,
                      EvalDatasetMapper datasetMapper, ChunkMapper chunkMapper,
                      PlatformTransactionManager transactionManager) {
        this.strategies = strategies;
        this.scorer = scorer;
        this.agentCases = agentCases;
        this.runClocks = runClocks;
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
        RunClock runStart = runClocks.startRun();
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
            runMapper.recordInputs(runId, EvalJson.write(identity), EvalJson.write(counts));
        } catch (RuntimeException e) {
            log.warn("Evaluation run {} failed while reading the embedding identity and chunk counts", runId, e);
            runMapper.fail(runId, "Failed while reading the embedding identity and chunk counts: "
                    + FailureReason.of(e));
            return;
        }
        int largestK = Collections.max(plan.kValues());
        for (EvalCaseEntity evalCase : plan.cases()) {
            for (int repeat = 1; repeat <= plan.repeats(); repeat++) {
                if (stopRequested.getAsBoolean()) {
                    runMapper.stop(runId);
                    return;
                }
                try {
                    if (plan.agentId() == null) {
                        retrieve(plan, evalCase, largestK);
                    } else if (!agentCases.run(plan, evalCase, repeat, runStart, stopRequested)) {
                        runMapper.stop(runId);
                        return;
                    }
                } catch (RuntimeException e) {
                    log.warn("Evaluation run {} failed at case {}, repeat {}", runId, evalCase.getExternalId(), repeat,
                            e);
                    runMapper.fail(runId, "Case " + evalCase.getExternalId()
                            + (plan.repeats() > 1 ? ", repeat " + repeat : "") + ": " + FailureReason.of(e));
                    return;
                }
            }
        }
        runMapper.complete(runId);
    }

    private void retrieve(Plan plan, EvalCaseEntity evalCase, int largestK) {
        List<EvalResultEntity> results = new ArrayList<>(plan.strategies().size());
        for (String name : plan.strategies()) {
            List<UUID> ranked = strategies.get(name)
                    .retrieve(new RetrievalRequest(evalCase.getQuestion(), plan.kbIds(), MetadataFilter.NONE, largestK))
                    .stream().map(RetrievedChunk::chunkId).toList();
            results.add(scorer.result(plan, evalCase, name, ranked));
        }
        transaction.executeWithoutResult(status -> {
            results.forEach(resultMapper::insert);
            runMapper.countCaseDone(plan.runId());
        });
    }

}
