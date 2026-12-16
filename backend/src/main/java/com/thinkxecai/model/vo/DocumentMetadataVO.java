package com.thinkxecai.model.vo;

import jakarta.annotation.Nullable;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.util.List;

/** What a logged section's document said about itself when it was retrieved; null or empty where it said nothing. */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DocumentMetadataVO {

    @Nullable
    private String docType;
    @Nullable
    private LocalDate effectiveFrom;
    @Nullable
    private LocalDate effectiveTo;
    /** The versions listed, or the one value all_supported. */
    private List<String> apiVersions;
    private List<String> errorCodes;

}
