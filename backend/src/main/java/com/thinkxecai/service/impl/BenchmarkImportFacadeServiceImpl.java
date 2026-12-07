package com.thinkxecai.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.benchmark.BenchmarkImporter;
import com.thinkxecai.benchmark.Release;
import com.thinkxecai.benchmark.ReleaseReader;
import com.thinkxecai.exception.BizException;
import com.thinkxecai.mapper.BenchmarkImportMapper;
import com.thinkxecai.mapper.EvalDatasetMapper;
import com.thinkxecai.model.entity.BenchmarkImportEntity;
import com.thinkxecai.model.entity.EvalDatasetEntity;
import com.thinkxecai.model.vo.BenchmarkImportReportVO;
import com.thinkxecai.model.vo.BenchmarkImportVO;
import com.thinkxecai.service.BenchmarkImportFacadeService;
import com.thinkxecai.service.MarkdownParserService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Starts benchmark imports and reads them back (ADR 077). One import runs at a time in this backend: the id of the
 * one it started is held here, and any other RUNNING row was left by a backend that stopped during an import. So
 * only one backend may run imports against a database.
 */
@Slf4j
@Service
public class BenchmarkImportFacadeServiceImpl implements BenchmarkImportFacadeService {

    private static final String PATH_VARIABLE = "THINKXECAI_DATASET_PATH";
    private static final String INTERRUPTED = "Interrupted: the backend stopped while the import ran.";

    private static final ObjectMapper JSON = new ObjectMapper();

    private final String datasetPath;
    private final Executor executor;
    private final BenchmarkImporter importer;
    private final BenchmarkImportMapper importMapper;
    private final EvalDatasetMapper datasetMapper;
    private final MarkdownParserService markdown;
    private final AtomicReference<UUID> running = new AtomicReference<>();

    public BenchmarkImportFacadeServiceImpl(@Value("${thinkxecai.benchmark.dataset-path:}") String datasetPath,
                                            @Qualifier("benchmarkImportExecutor") Executor executor,
                                            BenchmarkImporter importer, BenchmarkImportMapper importMapper,
                                            EvalDatasetMapper datasetMapper, MarkdownParserService markdown) {
        this.datasetPath = datasetPath;
        this.executor = executor;
        this.importer = importer;
        this.importMapper = importMapper;
        this.datasetMapper = datasetMapper;
        this.markdown = markdown;
    }

    @Override
    public BenchmarkImportVO startImport() {
        Release release = ReleaseReader.read(datasetFolder(), markdown);
        UUID importId;
        synchronized (this) {
            if (stillRunning(running.get())) {
                throw new BizException(409, "A benchmark import is already running.");
            }
            for (BenchmarkImportEntity stale : importMapper.listRunning()) {
                importMapper.fail(stale.getId(), INTERRUPTED);
            }
            EvalDatasetEntity existing = datasetMapper.selectByReleaseId(release.releaseId());
            if (existing != null && !existing.getManifestSha256().equalsIgnoreCase(release.manifestSha256())) {
                throw new BizException(409, "Release " + release.releaseId()
                        + " is already imported from a different manifest; a changed release needs a new release id.");
            }
            BenchmarkImportEntity started = BenchmarkImportEntity.builder()
                    .releaseId(release.releaseId()).datasetId(existing == null ? null : existing.getId()).build();
            importMapper.insertRunning(started);
            importId = started.getId();
            running.set(importId);
        }
        // Read before the worker starts: an accepted import answers RUNNING, however fast the worker finishes.
        BenchmarkImportVO accepted = getImport(importId);
        try {
            executor.execute(() -> {
                try {
                    importer.run(importId, release);
                } finally {
                    running.compareAndSet(importId, null);
                }
            });
        } catch (RuntimeException e) {
            running.compareAndSet(importId, null);
            importMapper.fail(importId, "Failed while starting: the import could not be scheduled.");
            throw e;
        }
        return accepted;
    }

    @Override
    public BenchmarkImportVO getImport(UUID importId) {
        BenchmarkImportEntity entity = importMapper.selectById(importId);
        if (entity == null) {
            throw new BizException(404, "Benchmark import not found: " + importId);
        }
        return toVO(entity);
    }

    /**
     * True while the import this backend started is still RUNNING. Its worker clears the id only after finishing
     * the row, so a finished row counts as not running: a client that reads COMPLETED may start the next one at once.
     */
    private boolean stillRunning(UUID importId) {
        if (importId == null) {
            return false;
        }
        BenchmarkImportEntity entity = importMapper.selectById(importId);
        return entity != null && BenchmarkImportVO.Status.RUNNING.name().equals(entity.getStatus());
    }

    /** The configured folder; the message names the variable, never the path itself. */
    private Path datasetFolder() {
        if (datasetPath == null || datasetPath.isBlank()) {
            throw new BizException(400, PATH_VARIABLE + " is not set; set it to the folder of a benchmark release.");
        }
        try {
            Path folder = Path.of(datasetPath.trim());
            if (Files.isDirectory(folder)) {
                return folder;
            }
        } catch (InvalidPathException e) {
            // Reported below, as a path that names no folder.
        }
        throw new BizException(400, PATH_VARIABLE + " does not name a folder this backend can read.");
    }

    private static BenchmarkImportVO toVO(BenchmarkImportEntity entity) {
        return BenchmarkImportVO.builder()
                .id(entity.getId().toString())
                .releaseId(entity.getReleaseId())
                .datasetId(entity.getDatasetId() == null ? null : entity.getDatasetId().toString())
                .status(BenchmarkImportVO.Status.valueOf(entity.getStatus()))
                .reason(entity.getReason())
                .report(entity.getReport() == null ? null : report(entity.getReport()))
                .startedAt(entity.getStartedAt())
                .finishedAt(entity.getFinishedAt())
                .build();
    }

    private static BenchmarkImportReportVO report(String json) {
        try {
            return JSON.readValue(json, BenchmarkImportReportVO.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("A stored import report could not be read", e);
        }
    }
}
