package com.thinkxecai.agent;

import com.thinkxecai.service.GeneratedMessageService;
import com.thinkxecai.service.RetrievalLogService;
import org.springframework.ai.model.tool.ToolCallingManager;

/**
 * The services every run shares, built once by {@link AgentRuntimeFactory} (ADR 107): where a run saves its messages,
 * who hears of each saved one, the retrieval log of its fixed retrieval, and the manager that runs its tools.
 */
record RuntimeServices(GeneratedMessageService generatedMessageService, GeneratedMessagePublisher publisher,
                       RetrievalLogService retrievalLog, ToolCallingManager toolCallingManager) {
}
