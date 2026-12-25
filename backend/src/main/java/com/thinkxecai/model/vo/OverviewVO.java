package com.thinkxecai.model.vo;

import org.springframework.lang.Nullable;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** The summary the overview page reads in one request (spec overview, ADR 105). */
public record OverviewVO(AgentsVO agents, ChatsVO chats, KnowledgeBasesVO knowledgeBases, EvaluationVO evaluation) {

    /** @param byMode a count for every registered RAG mode, zero included, by mode name */
    public record AgentsVO(int total, Map<String, Integer> byMode, List<AgentItemVO> items) {
    }

    public record AgentItemVO(String id, String name, String ragMode) {
    }

    /** @param recent the chats changed last, newest first */
    public record ChatsVO(int total, List<ChatItemVO> recent) {
    }

    /** @param agentId null, with {@code agentName}, when the chat's agent was deleted */
    public record ChatItemVO(String id, @Nullable String title, @Nullable String agentId, @Nullable String agentName,
                             LocalDateTime updatedAt) {
    }

    /** @param documents the documents of every knowledge base together */
    public record KnowledgeBasesVO(int total, int documents, List<KnowledgeBaseItemVO> items) {
    }

    public record KnowledgeBaseItemVO(String id, String name, int documents, int sections) {
    }

    public record EvaluationVO(int datasets, @Nullable LatestRunVO latestRun, @Nullable LatestScoringVO latestScoring) {
    }

    /** @param agentName the run's agent as it was run, null with {@code ragMode} for a retrieval run */
    public record LatestRunVO(String id, String datasetId, String datasetName, EvalRunVO.Kind kind,
                              @Nullable String agentName, @Nullable String ragMode, EvalRunVO.Status status,
                              int casesDone, int casesTotal, LocalDateTime startedAt) {
    }

    /**
     * The figures are the scoring report's overall ones; null until the scoring has completed, or while nothing they
     * need is judged.
     */
    public record LatestScoringVO(String id, String runId, EvalScoringVO.Status status, int casesDone, int casesTotal,
                                  LocalDateTime startedAt, @Nullable Double passRate, @Nullable Double faithfulness,
                                  @Nullable Double relevancy) {
    }

}
