package com.thinkxecai.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.benchmark.BenchmarkImporter;
import com.thinkxecai.benchmark.RecordStore;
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
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;

/**
 * Starts benchmark imports and reads them back (ADR 077). One import runs at a time in this backend, and never
 * while an evaluation run runs: {@link BackgroundWork} holds the job started here, and any other RUNNING import row
 * was left by a backend that stopped during an import. So only one backend may run imports against a database.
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
    private final RecordStore recordStore;
    private final BackgroundWork work;

    public BenchmarkImportFacadeServiceImpl(@Value("${thinkxecai.benchmark.dataset-path:}") String datasetPath,
                                            @Qualifier("benchmarkImportExecutor") Executor executor,
                                            BackgroundWork work, BenchmarkImporter importer,
                                            BenchmarkImportMapper importMapper, EvalDatasetMapper datasetMapper,
                                            MarkdownParserService markdown, RecordStore recordStore) {
        this.datasetPath = datasetPath;
        this.executor = executor;
        this.work = work;
        this.importer = importer;
        this.importMapper = importMapper;
        this.datasetMapper = datasetMapper;
        this.markdown = markdown;
        this.recordStore = recordStore;
    }

    @Override
    public BenchmarkImportVO startImport() {
        Release release = ReleaseReader.read(datasetFolder(), markdown);
        UUID importId = work.start(BackgroundWork.Kind.IMPORT, "A benchmark import is already running.",
                this::stillRunning, () -> {
                    for (BenchmarkImportEntity stale : importMapper.listRunning()) {
                        importMapper.fail(stale.getId(), INTERRUPTED);
                    }
                    EvalDatasetEntity existing = datasetMapper.selectByReleaseId(release.releaseId());
                    if (existing != null && !existing.getManifestSha256().equalsIgnoreCase(release.manifestSha256())) {
                        throw new BizException(409, "Release " + release.releaseId() + " is already imported from "
                                + "a different manifest; a changed release needs a new release id.");
                    }
                    refuseBesideAnotherReleasesRecords(release.releaseId());
                    BenchmarkImportEntity started = BenchmarkImportEntity.builder().releaseId(release.releaseId())
                            .datasetId(existing == null ? null : existing.getId()).build();
                    importMapper.insertRunning(started);
                    return started.getId();
                });
        // Read before the worker starts: an accepted import answers RUNNING, however fast the worker finishes.
        BenchmarkImportVO accepted = getImport(importId);
        try {
            executor.execute(() -> {
                try {
                    importer.run(importId, release);
                } finally {
                    work.finished(importId);
                }
            });
        } catch (RuntimeException e) {
            work.finished(importId);
            importMapper.fail(importId, "Failed while starting: the import could not be scheduled.");
            throw e;
        }
        return accepted;
    }

    /** One release's records are held at a time (ADR 092). */
    private void refuseBesideAnotherReleasesRecords(String releaseId) {
        recordStore.storedRelease().filter(stored -> !stored.equals(releaseId)).ifPresent(stored -> {
            throw new BizException(409, "The records of release " + stored + " are stored, and only one release's "
                    + "records are held at a time; clear them before importing another release.");
        });
    }

    @Override
    public BenchmarkImportVO getImport(UUID importId) {
        BenchmarkImportEntity entity = importMapper.selectById(importId);
        if (entity == null) {
            throw new BizException(404, "Benchmark import not found: " + importId);
        }
        return toVO(entity);
    }

    @Override
    public List<BenchmarkImportVO> listImports() {
        return importMapper.listAll().stream().map(BenchmarkImportFacadeServiceImpl::toVO).toList();
    }

    /** True while the import is still RUNNING; a finished row counts as not running, even before its worker ends. */
    private boolean stillRunning(UUID importId) {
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
