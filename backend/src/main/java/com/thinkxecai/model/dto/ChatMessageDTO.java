package com.thinkxecai.model.dto;

import com.thinkxecai.model.ChatMessageMetadata;
import com.thinkxecai.model.ChatMessageRole;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ChatMessageDTO {

    private UUID id;
    private UUID sessionId;
    /** The session's number of this message, given when it is saved (ADR 103). */
    private Long seq;
    private ChatMessageRole role;
    private String content;
    private ChatMessageMetadata metadata;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

}
