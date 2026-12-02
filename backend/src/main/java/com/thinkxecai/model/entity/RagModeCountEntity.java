package com.thinkxecai.model.entity;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** One stored RAG mode name and how many agents store it, for the startup check (ADR 071). */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class RagModeCountEntity {

    private String ragMode;
    private long agents;

}
