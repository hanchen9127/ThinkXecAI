package com.thinkxecai.model.entity;

import lombok.Data;

import java.util.UUID;

/** An agent as the overview lists it (not a table; ADR 105). */
@Data
public class OverviewAgentEntity {

    private UUID id;
    private String name;
    private String ragMode;

}
