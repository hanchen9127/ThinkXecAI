package com.thinkxecai.model.vo;

import com.thinkxecai.model.QuestionType;
import com.thinkxecai.model.vo.EvalScoredCaseVO.ShareVO;
import com.thinkxecai.model.vo.EvalScoredCaseVO.StatementVO;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * A completed scoring with nothing waiting, for the cross-check outside the application (ADR 101). It holds the
 * benchmark's text, so it is kept in a private folder and never committed.
 *
 * @param ragMode the mode of the run's agent
 * @param cases   its judged cases, by external id; a case without an answer is left out
 * @param leftOut the judged cases left out because their answer is gone (their chat session was deleted), so the
 *                cross-check knows its sample is smaller than what was judged
 */
public record EvalScoringExportVO(String scoringId, String runId, String ragMode, List<ExportedCaseVO> cases,
                                  int leftOut) {

    /**
     * One judged answer as its judge read it.
     *
     * @param sources    the tool results, or for a Naive or Hybrid run the retrieved sections, as the judge was shown
     * @param statements the required, then the forbidden ones, each with its final verdict
     */
    public record ExportedCaseVO(String caseId, String externalId, QuestionType questionType, int difficulty,
                                 String question, String answer, List<String> sources, List<StatementVO> statements,
                                 @Nullable ShareVO faithfulness, @Nullable ShareVO relevancy) {
    }

}
