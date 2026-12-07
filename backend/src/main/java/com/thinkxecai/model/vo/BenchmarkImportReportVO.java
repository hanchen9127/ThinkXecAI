package com.thinkxecai.model.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * What a completed import holds (spec benchmark-import): counts over the whole release, how many cases are fully
 * aligned, and every piece of document evidence that is not. Stored as {@code benchmark_import.report}.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BenchmarkImportReportVO {

    private int knowledgeBases;
    private int documents;
    private int cases;
    private int alignedCases;
    private int partialCases;
    private List<UnalignedEvidenceVO> unaligned;

}
