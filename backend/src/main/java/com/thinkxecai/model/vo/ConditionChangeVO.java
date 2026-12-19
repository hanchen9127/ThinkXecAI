package com.thinkxecai.model.vo;

import com.thinkxecai.conditions.ConditionChange;
import com.thinkxecai.datatool.ConditionField;
import jakarta.annotation.Nullable;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** One value a message set or cleared (ADR 096 §4). */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ConditionChangeVO {

    private String field;
    private ConditionField.Kind kind;
    private String value;
    private ConditionChange.Action action;
    /** A correction's old value; null otherwise. */
    @Nullable
    private String replaces;

}
