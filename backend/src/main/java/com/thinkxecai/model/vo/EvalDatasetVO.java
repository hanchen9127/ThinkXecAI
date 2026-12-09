package com.thinkxecai.model.vo;

import com.thinkxecai.model.DatasetSource;
import jakarta.annotation.Nullable;

import java.time.LocalDateTime;
import java.util.List;

/**
 * An evaluation dataset with the knowledge bases its runs search and its case counts by alignment.
 *
 * @param releaseId      null for a dataset not imported
 * @param manifestSha256 null for a dataset not imported
 * @param createdAt      UTC, without offset (ADR 034)
 */
public record EvalDatasetVO(String id, String name, DatasetSource source, @Nullable String releaseId,
                            @Nullable String manifestSha256, LocalDateTime createdAt,
                            List<DatasetKbVO> knowledgeBases, int cases, int alignedCases, int partialCases) {

    /** A knowledge base of the dataset. */
    public record DatasetKbVO(String kbId, String kbName) {
    }
}
