package com.thinkxecai.model.vo;

import com.thinkxecai.model.AlignmentStatus;
import com.thinkxecai.model.CaseSplit;
import com.thinkxecai.model.DatasetSource;
import com.thinkxecai.model.QuestionType;

/**
 * A case as a dataset's case list gives it: no evidence, only how many pieces of document evidence it has and how
 * many of them aligned.
 */
public record EvalCaseSummaryVO(String id, String externalId, String question, QuestionType questionType,
                                int difficulty, CaseSplit split, DatasetSource source,
                                AlignmentStatus alignmentStatus, int documentEvidence, int alignedEvidence) {
}
