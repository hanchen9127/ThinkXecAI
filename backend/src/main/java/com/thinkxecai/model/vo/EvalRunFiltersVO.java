package com.thinkxecai.model.vo;

import com.thinkxecai.model.CaseSplit;
import com.thinkxecai.model.QuestionType;
import jakarta.annotation.Nullable;

import java.util.List;

/** The filters a run chose its cases by (ADR 079); a filter not given is null. Also how eval_run.filters stores them. */
public record EvalRunFiltersVO(@Nullable List<QuestionType> questionTypes, @Nullable List<CaseSplit> splits,
                               @Nullable List<Integer> difficulties) {
}
