package com.thinkxecai.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/** Mirrors the session_condition table: one value an extraction set or cleared (ADR 096 §4). */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SessionConditionEntity {

    private UUID id;
    private UUID extractionId;
    private Integer position;
    private String field;
    /** {@code SCOPE}, {@code ID} or {@code VALUE}. */
    private String kind;
    private String value;
    /** {@code SET} or {@code CLEAR}. */
    private String action;
    private String replaces;

}
