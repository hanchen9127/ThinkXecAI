package com.thinkxecai.model.vo;

import jakarta.annotation.Nullable;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** How a section was found: each stage's rank or score, null where that stage did not run or did not find it. */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ProvenanceVO {

    @Nullable
    private Integer denseRank;
    @Nullable
    private Integer keywordRank;
    @Nullable
    private Double fusedScore;
    @Nullable
    private Double rerankScore;

}
