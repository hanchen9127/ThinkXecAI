package com.thinkxecai.model.vo;

import com.thinkxecai.model.CaseSplit;
import com.thinkxecai.model.QuestionType;
import jakarta.annotation.Nullable;

import java.util.List;
import java.util.Map;

/**
 * A run's results per case for one strategy and k (ADR 080), read from its stored results: each case's metrics at k,
 * its relevant sections with the rank each was found at, and its top k ranked sections with the hits marked.
 */
public record EvalCaseResultsVO(String runId, String strategy, int k, boolean missesOnly, List<CaseResultVO> cases) {

    /**
     * One case's result.
     *
     * @param measured false for a case with no aligned evidence (ADR 079)
     * @param metrics  each metric's value at k by name; null when not measured
     * @param relevant the case's relevant sections as the run stored them
     * @param ranked   the top k sections the strategy ranked, best first
     */
    public record CaseResultVO(String caseId, String externalId, String question, QuestionType questionType,
                               int difficulty, CaseSplit split, boolean measured,
                               @Nullable Map<String, Double> metrics, List<RelevantSectionVO> relevant,
                               List<RankedSectionVO> ranked) {
    }

    /** A relevant section, with the rank it was found at within k; null when not in the top k. */
    public record RelevantSectionVO(ChunkRefVO chunk, @Nullable Integer rank) {
    }

    /** A ranked section, 1 for the best, and whether it is one of the case's relevant sections. */
    public record RankedSectionVO(int rank, ChunkRefVO chunk, boolean relevant) {
    }
}
