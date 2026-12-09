package com.thinkxecai.mapper;

import com.thinkxecai.model.entity.BenchmarkImportEntity;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

/**
 * SQL lives in resources/mapper/BenchmarkImportMapper.xml. An import is inserted RUNNING (the partial unique index
 * benchmark_import_one_running refuses a second) and finished once, as COMPLETED or FAILED.
 */
public interface BenchmarkImportMapper {

    /** Inserts a RUNNING import; fills in the generated id and startedAt. */
    int insertRunning(BenchmarkImportEntity entity);

    BenchmarkImportEntity selectById(@Param("id") UUID id);

    /** Imports recorded as RUNNING: at most one. */
    List<BenchmarkImportEntity> listRunning();

    /** Every import, the latest started first. */
    List<BenchmarkImportEntity> listAll();

    int updateDataset(@Param("id") UUID id, @Param("datasetId") UUID datasetId);

    /** Marks a RUNNING import COMPLETED with its report; 0 when it is not running. */
    int complete(@Param("id") UUID id, @Param("report") String report);

    /** Marks a RUNNING import FAILED with the reason; 0 when it is not running. */
    int fail(@Param("id") UUID id, @Param("reason") String reason);

}
