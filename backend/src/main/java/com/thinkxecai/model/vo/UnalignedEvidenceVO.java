package com.thinkxecai.model.vo;

import com.thinkxecai.benchmark.EvidenceAligner;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** A piece of a case's document evidence that did not align to a chunk, with the reason. */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class UnalignedEvidenceVO {

    /** The case's external id, as the release names it. */
    private String caseId;
    private String evidenceId;
    private EvidenceAligner.Reason reason;

}
