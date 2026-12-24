package com.thinkxecai.model.vo;

import com.thinkxecai.model.ChatMessageMetadata;
import com.thinkxecai.model.ChatMessageRole;
import jakarta.annotation.Nullable;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ChatMessageVO {

    private String id;
    private String sessionId;
    /** The message's number in its session, from 1, in the order messages were saved (ADR 103). */
    private Long seq;
    private ChatMessageRole role;
    @Nullable
    private String content;
    @Nullable
    private ChatMessageMetadata metadata;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

}
