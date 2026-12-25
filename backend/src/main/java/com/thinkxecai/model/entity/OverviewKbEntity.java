package com.thinkxecai.model.entity;

import lombok.Data;

import java.util.UUID;

/** A knowledge base with its number of documents and sections (not a table; ADR 105). */
@Data
public class OverviewKbEntity {

    private UUID id;
    private String name;
    private Integer documents;
    private Integer sections;

}
