package com.thinkxecai.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/** Mirrors the eval_dataset table (V8, ADR 077). {@code releaseId} and {@code manifestSha256} are set for a BENCHMARK dataset only. */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EvalDatasetEntity {

    private UUID id;
    private String name;
    private String source;
    private String releaseId;
    private String manifestSha256;
    private LocalDateTime createdAt;

}
