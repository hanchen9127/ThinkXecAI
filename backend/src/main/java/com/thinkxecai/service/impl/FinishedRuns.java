package com.thinkxecai.service.impl;

import com.thinkxecai.exception.BizException;
import com.thinkxecai.mapper.EvalRunMapper;
import com.thinkxecai.model.entity.EvalRunEntity;
import com.thinkxecai.model.vo.EvalRunVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * The one check before a run's stored results are read (ADR 079): a run that is running has not finished storing
 * them, and a failed run has no report, so both are refused with 409; an unknown run is 404.
 */
@Component
@RequiredArgsConstructor
class FinishedRuns {

    private final EvalRunMapper runMapper;

    /** The run, completed or stopped. */
    EvalRunEntity require(UUID runId) {
        EvalRunEntity run = runMapper.selectById(runId);
        if (run == null) {
            throw new BizException(404, "Evaluation run not found: " + runId);
        }
        EvalRunVO.Status status = EvalRunVO.Status.valueOf(run.getStatus());
        if (status == EvalRunVO.Status.RUNNING) {
            throw new BizException(409, "The run is still running; its report is ready once it has completed or "
                    + "been stopped.");
        }
        if (status == EvalRunVO.Status.FAILED) {
            throw new BizException(409, "The run failed, so it has no report: " + run.getReason());
        }
        return run;
    }
}
