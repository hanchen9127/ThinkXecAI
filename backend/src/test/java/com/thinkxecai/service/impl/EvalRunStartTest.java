package com.thinkxecai.service.impl;

import com.thinkxecai.converter.AgentConverter;
import com.thinkxecai.evaluation.EvalRunner;
import com.thinkxecai.exception.BizException;
import com.thinkxecai.mapper.AgentMapper;
import com.thinkxecai.mapper.EvalCaseMapper;
import com.thinkxecai.mapper.EvalDatasetMapper;
import com.thinkxecai.mapper.EvalRunMapper;
import com.thinkxecai.mapper.EvalScoringMapper;
import com.thinkxecai.model.entity.EvalCaseEntity;
import com.thinkxecai.model.entity.EvalDatasetEntity;
import com.thinkxecai.model.entity.EvalDatasetKbEntity;
import com.thinkxecai.model.entity.EvalRunEntity;
import com.thinkxecai.model.request.StartEvalRunRequest;
import com.thinkxecai.model.vo.EvalRunVO;
import com.thinkxecai.rag.mode.RagModeRegistry;
import com.thinkxecai.rag.retrieval.RetrievalStrategy;
import com.thinkxecai.rag.retrieval.RetrievalStrategyRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * How a run is handed to its worker, with the worker's executor replaced by one that refuses it. The run rows
 * live in a map behind a mocked mapper, as in the import's start test.
 */
class EvalRunStartTest {

    private static final UUID DATASET = UUID.randomUUID();

    private final Map<UUID, EvalRunEntity> rows = new HashMap<>();
    private final EvalRunMapper runMapper = mock(EvalRunMapper.class);
    private final EvalDatasetMapper datasetMapper = mock(EvalDatasetMapper.class);
    private final EvalCaseMapper caseMapper = mock(EvalCaseMapper.class);
    private final RetrievalStrategy naive = mock(RetrievalStrategy.class);

    @BeforeEach
    void rowsInAMap() {
        when(naive.name()).thenReturn("naive");
        when(datasetMapper.selectById(DATASET)).thenReturn(EvalDatasetEntity.builder().id(DATASET).build());
        when(datasetMapper.listKbs(DATASET)).thenReturn(List.of(
                EvalDatasetKbEntity.builder().datasetId(DATASET).kbId(UUID.randomUUID()).build()));
        when(caseMapper.listForRun(any(), any(), any(), any())).thenReturn(List.of(
                EvalCaseEntity.builder().id(UUID.randomUUID()).externalId("Q-1").question("q").build()));
        when(runMapper.insertRunning(any())).thenAnswer(invocation -> {
            EvalRunEntity entity = invocation.getArgument(0);
            entity.setId(UUID.randomUUID());
            rows.put(entity.getId(), EvalRunEntity.builder().id(entity.getId()).datasetId(DATASET)
                    .kind(entity.getKind()).strategies(entity.getStrategies()).kValues(entity.getKValues()).filters(entity.getFilters())
                    .status("RUNNING").casesTotal(entity.getCasesTotal()).casesDone(0).build());
            return 1;
        });
        when(runMapper.selectById(any())).thenAnswer(invocation -> copy(rows.get(invocation.<UUID>getArgument(0))));
        when(runMapper.listRunning()).thenReturn(List.of());
        doAnswer(invocation -> {
            rows.get(invocation.<UUID>getArgument(0)).setStatus("FAILED");
            rows.get(invocation.<UUID>getArgument(0)).setReason(invocation.getArgument(1));
            return 1;
        }).when(runMapper).fail(any(), anyString());
    }

    @Test
    void aRunTheExecutorRefusesIsMarkedFailedAndDoesNotBlockTheNext() {
        Executor refusingOnce = new Executor() {
            private boolean refused;

            @Override
            public void execute(Runnable task) {
                if (!refused) {
                    refused = true;
                    throw new RejectedExecutionException("shut down");
                }
            }
        };
        EvalRunFacadeServiceImpl service = service(refusingOnce);

        assertThatThrownBy(() -> service.startRun(request())).isInstanceOf(RejectedExecutionException.class);

        assertThat(rows.values()).singleElement().satisfies(row -> {
            assertThat(row.getStatus()).isEqualTo("FAILED");
            assertThat(row.getReason()).isEqualTo("Failed while starting: the run could not be scheduled.");
        });
        // Mark the refused row RUNNING again, so only a job still held could block the next run.
        rows.values().forEach(row -> row.setStatus("RUNNING"));
        assertThatCode(() -> assertThat(service.startRun(request()).getStatus()).isEqualTo(EvalRunVO.Status.RUNNING))
                .doesNotThrowAnyException();
    }

    // The cases are read only once the run holds the lock, so an import cannot change them in between.
    @Test
    void aRunRefusedWhileAnImportRunsReadsNoCase() {
        BackgroundWork work = new BackgroundWork();
        work.start(BackgroundWork.Kind.IMPORT, "unused", id -> true, UUID::randomUUID);

        assertThatThrownBy(() -> service(Runnable::run, work).startRun(request()))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(409));

        verify(datasetMapper, never()).listKbs(any());
        verify(caseMapper, never()).listForRun(any(), any(), any(), any());
        assertThat(rows).isEmpty();
    }

    private EvalRunFacadeServiceImpl service(Executor executor) {
        return service(executor, new BackgroundWork());
    }

    private EvalRunFacadeServiceImpl service(Executor executor, BackgroundWork work) {
        return new EvalRunFacadeServiceImpl(executor, work, mock(EvalRunner.class),
                new RetrievalStrategyRegistry(List.of(naive)), runMapper, datasetMapper, caseMapper,
                mock(AgentMapper.class), mock(AgentConverter.class), mock(RagModeRegistry.class),
                mock(EvalScoringMapper.class), "");
    }

    private static StartEvalRunRequest request() {
        return StartEvalRunRequest.builder().datasetId(DATASET).strategies(List.of("naive")).kValues(List.of(3))
                .build();
    }

    private static EvalRunEntity copy(EvalRunEntity row) {
        return row == null ? null : new EvalRunEntity(row.getId(), row.getDatasetId(), row.getReleaseId(),
                row.getManifestSha256(), row.getKind(), row.getAgentId(), row.getAgent(), row.getRepeats(),
                row.getStrategies(), row.getStrategySettings(), row.getKValues(), row.getFilters(),
                row.getEmbeddingIdentity(), row.getKbChunkCounts(), row.getStatus(), row.getReason(),
                row.getCasesTotal(), row.getCasesDone(), row.getStartedAt(), row.getFinishedAt());
    }
}
