package com.thinkxecai.model.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * A data tool pack as people choose it (ADR 083): {@code name} is what an agent's {@code allowedToolPacks} stores,
 * {@code label} and {@code description} what people read, and {@code tools} what a run of a mode that offers packs
 * gives the model.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ToolPackVO {

    private String name;
    private String label;
    private String description;
    private List<ToolPackToolVO> tools;

}
