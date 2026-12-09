package com.thinkxecai.service;

import com.thinkxecai.model.request.StartEvalRunRequest;
import com.thinkxecai.model.vo.EvalRunVO;

import java.util.List;
import java.util.UUID;

public interface EvalRunFacadeService {

    /**
     * Checks the request, chooses the cases, records a RUNNING run, and runs it in the background (ADR 079). Refused
     * with 404 (unknown dataset), 400 (a strategy not registered, repeated strategies or k values, a dataset without
     * knowledge bases, filters that match no case) or 409 (a run or an import is running), creating nothing.
     */
    EvalRunVO startRun(StartEvalRunRequest request);

    /** 404 for an unknown id. */
    EvalRunVO getRun(UUID runId);

    /** The runs of a dataset, or every run when {@code datasetId} is null, latest first. 404 for an unknown dataset. */
    List<EvalRunVO> listRuns(UUID datasetId);

    /** The names of the registered retrieval strategies, in name order. */
    List<String> listStrategies();

    /**
     * Asks the running run to stop before its next case and returns it as it is now; a run that is not running is
     * returned unchanged. 404 for an unknown id.
     */
    EvalRunVO stopRun(UUID runId);

}
