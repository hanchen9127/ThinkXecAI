package com.thinkxecai.model.vo;

import com.thinkxecai.model.AlignmentStatus;
import com.thinkxecai.model.CaseSplit;
import com.thinkxecai.model.DatasetSource;
import com.thinkxecai.model.QuestionType;
import jakarta.annotation.Nullable;

import java.time.LocalDateTime;
import java.util.List;

/**
 * One case with what a retrieval is measured on: its document evidence, each piece with the chunk it aligned to or
 * the reason it did not. Answer-level fields are not given until an evaluation reads them.
 *
 * @param asOf UTC, without offset (ADR 034); null when the case is not set at an instant
 */
public record EvalCaseVO(String id, String datasetId, String externalId, String question, QuestionType questionType,
                         int difficulty, CaseSplit split, DatasetSource source, AlignmentStatus alignmentStatus,
                         @Nullable LocalDateTime asOf, @Nullable String apiVersionContext,
                         @Nullable String referenceAnswer, List<EvidenceVO> documents) {

    /**
     * A piece of document evidence.
     *
     * @param chunk  the chunk it aligned to; null when it did not
     * @param reason why it did not align; null when it did
     */
    public record EvidenceVO(String evidenceId, String docId, String section, @Nullable ChunkRefVO chunk,
                             @Nullable String reason) {
    }
}
