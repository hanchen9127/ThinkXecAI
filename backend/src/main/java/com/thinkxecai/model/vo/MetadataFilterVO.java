package com.thinkxecai.model.vo;

import jakarta.annotation.Nullable;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.util.List;

/** The metadata filter a retrieval applied; null or empty parts set no condition. */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class MetadataFilterVO {

    @Nullable
    private LocalDate effectiveAt;
    @Nullable
    private String apiVersion;
    private List<String> docTypes;
    private List<String> errorCodes;

}
