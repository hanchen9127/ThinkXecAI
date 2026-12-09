package com.thinkxecai.service;

import com.thinkxecai.model.vo.BenchmarkImportVO;

import java.util.List;
import java.util.UUID;

public interface BenchmarkImportFacadeService {

    /**
     * Checks the dataset path and the release, records a RUNNING import, and starts it in the background (ADR 077).
     * Refused with 400 (no path, not a folder, a release that fails its checks) or 409 (an import is running; the
     * release id is imported with another manifest), creating nothing.
     */
    BenchmarkImportVO startImport();

    /** 404 for an unknown id. */
    BenchmarkImportVO getImport(UUID importId);

    /** Every import, the latest started first, each with its report when completed. */
    List<BenchmarkImportVO> listImports();

}
