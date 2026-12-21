package com.thinkxecai.model.vo;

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
public class ChatSessionVO {

    private String id;
    @Nullable
    private String agentId;
    @Nullable
    private String title;
    /** The evaluation run the session belongs to, which makes it read-only (ADR 097); null for a chat. */
    @Nullable
    private String evalRunId;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

}
