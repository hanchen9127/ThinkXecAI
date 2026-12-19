package com.thinkxecai.model.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * One extraction of a session (ADR 096 §4): the user message it read, whether it failed, what it changed, and the
 * conditions after it: scope fields and plain values, then id kinds, each in the order first set.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CaseConditionEntryVO {

    private String messageId;
    private Boolean failed;
    private List<ConditionChangeVO> changes;
    private List<ConditionValueVO> conditions;

}
