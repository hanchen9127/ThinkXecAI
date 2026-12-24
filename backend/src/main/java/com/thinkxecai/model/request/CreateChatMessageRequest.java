package com.thinkxecai.model.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.UUID;

/**
 * Always a user message (ADR 031): there is no role, metadata, or agentId. Assistant, tool, and system
 * messages are written only by the agent runtime; the agent is resolved from the session. {@code requestId} is made
 * by the client: sent again with the same content, it returns the message saved the first time (ADR 102).
 */
@Data
public class CreateChatMessageRequest {

    @NotNull
    private UUID sessionId;
    @NotNull
    private UUID requestId;
    @NotBlank
    @Size(max = RequestLimits.TEXT)
    private String content;

}
