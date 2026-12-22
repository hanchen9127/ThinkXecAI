package com.thinkxecai.model.entity;

import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

/** A row of {@code eval_answer_score} with its case's external id and question type, as reads list it. */
@Data
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class EvalScoredCaseEntity extends EvalAnswerScoreEntity {

    private String externalId;
    private String questionType;

}
