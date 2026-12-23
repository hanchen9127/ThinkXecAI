package com.thinkxecai.model.entity;

import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

/**
 * A row of {@code eval_answer_score} with its case's external id, question type, question and statements, as reads
 * list it. The statements are the case's stored JSON lists.
 */
@Data
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class EvalScoredCaseEntity extends EvalAnswerScoreEntity {

    private String externalId;
    private String questionType;
    private Integer difficulty;
    private String question;
    private String requiredAssertions;
    private String negativeAssertions;

}
