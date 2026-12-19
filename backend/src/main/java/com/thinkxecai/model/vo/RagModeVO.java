package com.thinkxecai.model.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * A RAG mode as people choose it (ADR 071): {@code name} is what an agent's {@code ragMode} stores, {@code label}
 * and {@code description} what the agent form and profile show, {@code isDefault} marks the mode a new agent
 * gets, and {@code offersDataToolPacks} whether its runs offer the agent's data tool packs (ADR 083).
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RagModeVO {

    private String name;
    private String label;
    private String description;
    /**
     * A {@code Boolean}, not a {@code boolean}: Lombok then writes {@code getIsDefault()}, which JSON and the API
     * document name {@code isDefault}; for a {@code boolean} it would write {@code isDefault()}, named
     * {@code default}.
     */
    private Boolean isDefault;
    private boolean offersDataToolPacks;

}
