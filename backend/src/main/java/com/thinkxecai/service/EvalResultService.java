package com.thinkxecai.service;

import com.thinkxecai.model.vo.EvalCaseResultsVO;

import java.util.UUID;

public interface EvalResultService {

    /**
     * The run's results per case for one strategy and k, from its stored results only (ADR 080); with
     * {@code missesOnly}, only the measured cases with recall 0 at k. 404 for an unknown run; 409 while it runs or
     * when it failed; 400 naming the field for a missing strategy or k, or one the run did not use.
     */
    EvalCaseResultsVO getCaseResults(UUID runId, String strategy, Integer k, boolean missesOnly);

}
