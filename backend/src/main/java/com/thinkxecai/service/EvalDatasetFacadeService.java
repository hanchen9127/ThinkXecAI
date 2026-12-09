package com.thinkxecai.service;

import com.thinkxecai.model.CaseSplit;
import com.thinkxecai.model.QuestionType;
import com.thinkxecai.model.vo.EvalCaseSummaryVO;
import com.thinkxecai.model.vo.EvalCaseVO;
import com.thinkxecai.model.vo.EvalDatasetVO;

import java.util.List;
import java.util.UUID;

/** Reads evaluation datasets and their cases, as stored. */
public interface EvalDatasetFacadeService {

    /** Every dataset, newest first. */
    List<EvalDatasetVO> listDatasets();

    /** 404 for an unknown id. */
    EvalDatasetVO getDataset(UUID datasetId);

    /**
     * The dataset's cases that match the filters, by external id; a null filter does not restrict. 404 for an unknown
     * dataset; 400 naming the filter for an empty filter or a difficulty outside 1 to 5.
     */
    List<EvalCaseSummaryVO> listCases(UUID datasetId, List<QuestionType> questionTypes, List<CaseSplit> splits,
                                      List<Integer> difficulties);

    /** A case with its document evidence and the names of the chunks it aligned to. 404 for an unknown id. */
    EvalCaseVO getCase(UUID caseId);

}
