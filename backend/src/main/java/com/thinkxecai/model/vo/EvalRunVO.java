package com.thinkxecai.model.vo;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.thinkxecai.rag.embedding.EmbeddingIdentity;
import jakarta.annotation.Nullable;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * An evaluation run as the API gives it (ADR 079, 097): its status, and what it measured, so two runs can
 * be compared. {@code embeddingIdentity} is the identity the run searched with, not a knowledge base's.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EvalRunVO {

    /** RUNNING until the run ends as COMPLETED, FAILED, or STOPPED. */
    public enum Status { RUNNING, COMPLETED, FAILED, STOPPED }

    /** RETRIEVAL scores retrieval strategies; AGENT asks each case of an agent, of any mode (ADR 100). */
    public enum Kind { RETRIEVAL, AGENT }

    private String id;
    private String datasetId;
    /** The dataset's release when the run started; null for a hand-made dataset. */
    @Nullable
    private String releaseId;
    @Nullable
    private String manifestSha256;
    private Kind kind;
    /** AGENT only: the agent as it was when the run was accepted. */
    @Nullable
    private EvalRunAgentVO agent;
    /** How many times each case is asked, 1 to 5; always 1 for a retrieval run. */
    private int repeats;
    private List<String> strategies;
    /**
     * Each strategy's settings when the run was accepted, by strategy name, empty for a strategy without any; null
     * for a run from before they were recorded (ADR 089).
     */
    @Nullable
    private Map<String, Map<String, Integer>> strategySettings;
    // Lombok copies @JsonProperty to the accessors; without it Jackson would name the property "kvalues".
    @JsonProperty("kValues")
    private List<Integer> kValues;
    private EvalRunFiltersVO filters;
    /** Null until the run has read it, and on a run that failed before. */
    @Nullable
    private EmbeddingIdentity embeddingIdentity;
    /** The dataset's knowledge bases and their chunk counts at the start; null until read. */
    @Nullable
    private List<KbChunkCountVO> knowledgeBases;
    private Status status;
    /** FAILED only. */
    @Nullable
    private String reason;
    /** The cases the filters chose. */
    private Integer casesTotal;
    /** The cases whose results are stored. */
    private Integer casesDone;
    /** UTC, without offset (ADR 034). */
    private LocalDateTime startedAt;
    /** UTC, without offset; null while RUNNING. */
    @Nullable
    private LocalDateTime finishedAt;

}
