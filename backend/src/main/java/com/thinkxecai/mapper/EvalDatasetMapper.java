package com.thinkxecai.mapper;

import com.thinkxecai.model.entity.EvalDatasetEntity;
import com.thinkxecai.model.entity.EvalDatasetKbEntity;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

/** SQL lives in resources/mapper/EvalDatasetMapper.xml. Datasets and their corpus rows (V8, ADR 077). */
public interface EvalDatasetMapper {

    /** Fills in the database-generated id and createdAt. */
    int insert(EvalDatasetEntity entity);

    /** The dataset imported from this release, or null. */
    EvalDatasetEntity selectByReleaseId(@Param("releaseId") String releaseId);

    int insertKb(EvalDatasetKbEntity entity);

    /** A dataset's corpus rows, by corpus name. */
    List<EvalDatasetKbEntity> listKbs(@Param("datasetId") UUID datasetId);

}
