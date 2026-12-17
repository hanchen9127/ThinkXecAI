package com.thinkxecai.service.impl;

import com.thinkxecai.benchmark.BenchmarkFixture;
import com.thinkxecai.benchmark.BenchmarkImporter;
import com.thinkxecai.benchmark.RecordStore;
import com.thinkxecai.mapper.BenchmarkImportMapper;
import com.thinkxecai.mapper.EvalDatasetMapper;
import com.thinkxecai.model.entity.BenchmarkImportEntity;
import com.thinkxecai.model.vo.BenchmarkImportVO;
import com.thinkxecai.model.vo.BenchmarkImportVO.Status;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * How an import is handed to its worker, with the worker's executor replaced: one that runs the import before
 * {@code execute} returns, and one that refuses it. The import rows live in a map behind a mocked mapper.
 */
class BenchmarkImportStartTest {

    @TempDir
    private Path temp;

    private final Map<UUID, BenchmarkImportEntity> rows = new HashMap<>();
    private final BenchmarkImportMapper importMapper = mock(BenchmarkImportMapper.class);
    private final BenchmarkImporter importer = mock(BenchmarkImporter.class);
    private Path release;

    @BeforeEach
    void rowsInAMap() {
        release = BenchmarkFixture.copyTo(temp.resolve("release"));
        when(importMapper.insertRunning(any())).thenAnswer(invocation -> {
            BenchmarkImportEntity entity = invocation.getArgument(0);
            entity.setId(UUID.randomUUID());
            rows.put(entity.getId(), BenchmarkImportEntity.builder().id(entity.getId())
                    .releaseId(entity.getReleaseId()).status("RUNNING").build());
            return 1;
        });
        when(importMapper.selectById(any())).thenAnswer(invocation -> copy(rows.get(invocation.<UUID>getArgument(0))));
        when(importMapper.listRunning()).thenReturn(List.of());
        doAnswer(invocation -> {
            rows.get(invocation.<UUID>getArgument(0)).setStatus("FAILED");
            rows.get(invocation.<UUID>getArgument(0)).setReason(invocation.getArgument(1));
            return 1;
        }).when(importMapper).fail(any(), anyString());
        doAnswer(invocation -> {
            rows.get(invocation.<UUID>getArgument(0)).setStatus("COMPLETED");
            return null;
        }).when(importer).run(any(), any());
    }

    // Scenario: An import completes in the background (the POST answers RUNNING, however fast the worker is)
    @Test
    void anImportFinishedBeforeThePostAnswersIsStillAnsweredRunning() {
        BenchmarkImportVO started = service(Runnable::run).startImport();

        assertThat(started.getStatus()).isEqualTo(Status.RUNNING);
        assertThat(rows.get(UUID.fromString(started.getId())).getStatus()).isEqualTo("COMPLETED");
    }

    @Test
    void anImportTheExecutorRefusesIsMarkedFailedAndDoesNotBlockTheNext() {
        Executor refusing = task -> {
            throw new RejectedExecutionException("shut down");
        };

        assertThatThrownBy(service(refusing)::startImport).isInstanceOf(RejectedExecutionException.class);

        assertThat(rows.values()).singleElement().satisfies(row -> {
            assertThat(row.getStatus()).isEqualTo("FAILED");
            assertThat(row.getReason()).isEqualTo("Failed while starting: the import could not be scheduled.");
        });
    }

    @Test
    void aRefusedImportDoesNotCountAsRunning() {
        Executor refusingOnce = new Executor() {
            private boolean refused;

            @Override
            public void execute(Runnable task) {
                if (!refused) {
                    refused = true;
                    throw new RejectedExecutionException("shut down");
                }
                task.run();
            }
        };
        BenchmarkImportFacadeServiceImpl service = service(refusingOnce);
        assertThatThrownBy(service::startImport).isInstanceOf(RejectedExecutionException.class);
        // The refused row is FAILED; mark it RUNNING again, so only the held id could still block the next import.
        rows.values().forEach(row -> row.setStatus("RUNNING"));

        assertThat(service.startImport().getStatus()).isEqualTo(Status.RUNNING);
    }

    private BenchmarkImportFacadeServiceImpl service(Executor executor) {
        return new BenchmarkImportFacadeServiceImpl(release.toString(), executor, new BackgroundWork(), importer,
                importMapper, mock(EvalDatasetMapper.class), new MarkdownParserServiceImpl(), mock(RecordStore.class));
    }

    private static BenchmarkImportEntity copy(BenchmarkImportEntity row) {
        return row == null ? null : new BenchmarkImportEntity(row.getId(), row.getReleaseId(), row.getDatasetId(),
                row.getStatus(), row.getReason(), row.getReport(), row.getStartedAt(), row.getFinishedAt());
    }
}
