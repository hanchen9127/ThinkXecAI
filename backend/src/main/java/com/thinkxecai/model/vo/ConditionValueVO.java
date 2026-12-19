package com.thinkxecai.model.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** One field's current values: one for a scope field or plain value, the ids in order for an id kind. */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ConditionValueVO {

    private String field;
    private List<String> values;

}
