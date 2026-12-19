package com.thinkxecai.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * chat_message.metadata. Assistant messages that request tools carry {@code toolCalls}; tool
 * messages carry the single {@code toolResponse} they answer; an assistant reply from a model call
 * carries the call's {@code usage} when the provider reported it (ADR 076); a question an Agentic run asked the user
 * carries {@code askUser} (ADR 096); other messages have no
 * metadata. Own types rather than Spring AI's so the stored JSON does not move with Spring AI versions;
 * the agent runtime maps between them. Absent fields are left out and unknown ones ignored, so older
 * rows read a newer field as null.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public record ChatMessageMetadata(List<ToolCallMetadata> toolCalls, ToolResponseMetadata toolResponse,
                                  TokenUsage usage, AskUserMetadata askUser) {

    public ChatMessageMetadata(List<ToolCallMetadata> toolCalls, ToolResponseMetadata toolResponse, TokenUsage usage) {
        this(toolCalls, toolResponse, usage, null);
    }

    /** Metadata without usage: tool messages, and the memory's copies, which the model never sees usage in. */
    public ChatMessageMetadata(List<ToolCallMetadata> toolCalls, ToolResponseMetadata toolResponse) {
        this(toolCalls, toolResponse, null);
    }

}
