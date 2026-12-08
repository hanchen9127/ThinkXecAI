package com.thinkxecai.service;

import com.thinkxecai.model.vo.EvalRunReportVO;

import java.util.UUID;

public interface EvalReportService {

    /**
     * The run's report, computed from its stored results only (ADR 079). 404 for an unknown run; 409 while it runs
     * or when it failed.
     */
    EvalRunReportVO getReport(UUID runId);

}
