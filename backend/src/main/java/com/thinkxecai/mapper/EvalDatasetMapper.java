package com.thinkxecai.mapper;

import com.thinkxecai.model.entity.EvalDatasetEntity;
import com.thinkxecai.model.entity.EvalDatasetKbEntity;
import com.thinkxecai.model.entity.EvalDatasetKbNameEntity;
import com.thinkxecai.model.entity.EvalDatasetSummaryEntity;
import com.thinkxecai.model.entity.KbChunkCountEntity;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

/** SQL lives in resources/mapper/EvalDatasetMapper.xml. Datasets and their corpus rows (V8, ADR 077). */
public interface EvalDatasetMapper {

    /** Fills in the database-generated id and createdAt. */
    int insert(EvalDatasetEntity entity);

    /** The dataset, or null. */
    EvalDatasetEntity selectById(@Param("id") UUID id);

    /** The dataset imported from this release, or null. */
    EvalDatasetEntity selectByReleaseId(@Param("releaseId") String releaseId);

    int insertKb(EvalDatasetKbEntity entity);

    /** A dataset's corpus rows, by corpus name. */
    List<EvalDatasetKbEntity> listKbs(@Param("datasetId") UUID datasetId);

    /** Every dataset with its case counts by alignment, newest first. */
    List<EvalDatasetSummaryEntity> listSummaries();

    /** One dataset with its case counts by alignment, or null. */
    EvalDatasetSummaryEntity selectSummary(@Param("id") UUID id);

    /** The knowledge bases of one dataset, or of every dataset when {@code datasetId} is null, by corpus name. */
    List<EvalDatasetKbNameEntity> listKbNames(@Param("datasetId") UUID datasetId);

    /** A dataset's knowledge bases with their names and chunk counts, by corpus name. */
    List<KbChunkCountEntity> listKbChunkCounts(@Param("datasetId") UUID datasetId);

}
