package com.thinkxecai.model.vo;

import com.thinkxecai.evaluation.metric.SetScores;
import com.thinkxecai.model.AgentCaseOutcome;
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
     * One case's result; in an agent run, one repeat of it (ADR 100), each case's repeats in order.
     *
     * @param repeat   which repeat, from 1; 1 for a retrieval run
     * @param measured false for a case with no aligned evidence (ADR 079), and for a failed Agentic case
     * @param metrics  each metric's value at k by name; null when not measured
     * @param relevant the case's relevant sections as the run stored them
     * @param ranked   the top k sections the strategy ranked, best first
     * @param agentic  how an Agentic run's case went (ADR 097); null for a retrieval run
     */
    public record CaseResultVO(String caseId, int repeat, String externalId, String question, QuestionType questionType,
                               int difficulty, CaseSplit split, boolean measured,
                               @Nullable Map<String, Double> metrics, List<RelevantSectionVO> relevant,
                               List<RankedSectionVO> ranked, @Nullable AgenticCaseVO agentic) {
    }

    /**
     * How the agent's run of one case went, as stored.
     *
     * @param reason          why it failed; null for every other outcome
     * @param maxPromptTokens the largest prompt of one model call; null, as {@code totalTokens}, without usage
     * @param sections        over every section returned, whatever its rank; null when not measured
     * @param records         over every record returned; null when not measured
     * @param returnedRecords the records its data tools returned, in the order first returned
     * @param expectedRecords the ids of the records the case expects
     * @param sessionId       the session it was asked in, which shows its trace; null when that is gone
     * @param turns           how many replies the simulated user gave (ADR 100); 0 for a case asked once
     */
    public record AgenticCaseVO(AgentCaseOutcome outcome, @Nullable String reason, int modelCalls, int toolCalls,
                                @Nullable Integer maxPromptTokens, @Nullable Integer totalTokens, int toolResultChars,
                                @Nullable SetScores sections, @Nullable SetScores records,
                                List<ReturnedRecordVO> returnedRecords, List<String> expectedRecords,
                                @Nullable String sessionId, int turns) {
    }

    /** A record a data tool returned, and whether the case expects it. */
    public record ReturnedRecordVO(String id, boolean expected) {
    }

    /** A relevant section, with the rank it was found at within k; null when not in the top k. */
    public record RelevantSectionVO(ChunkRefVO chunk, @Nullable Integer rank) {
    }

    /** A ranked section, 1 for the best, and whether it is one of the case's relevant sections. */
    public record RankedSectionVO(int rank, ChunkRefVO chunk, boolean relevant) {
    }
}
