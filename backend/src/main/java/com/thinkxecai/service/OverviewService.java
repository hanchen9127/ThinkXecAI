package com.thinkxecai.service;

import com.thinkxecai.model.vo.OverviewVO;

/** The summary of the app the overview page shows (spec overview, ADR 105). */
public interface OverviewService {

    /** Reads everything in one read-only transaction. */
    OverviewVO read();

}
