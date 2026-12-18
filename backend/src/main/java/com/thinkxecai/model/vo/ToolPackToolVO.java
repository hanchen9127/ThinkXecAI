package com.thinkxecai.model.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** One tool of a data tool pack: the name the model calls, its group, and its description (ADR 094). */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ToolPackToolVO {

    private String name;
    private String group;
    private String description;

}
