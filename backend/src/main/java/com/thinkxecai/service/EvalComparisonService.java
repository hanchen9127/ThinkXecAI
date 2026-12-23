package com.thinkxecai.service;

import com.thinkxecai.model.vo.EvalComparisonVO;

import java.util.List;
import java.util.UUID;

/** Compares completed scorings of one dataset on the cases all of them scored (ADR 101). */
public interface EvalComparisonService {

    /**
     * The scorings side by side, in the order named. 400 for fewer than 2 or more than 3, a scoring named twice, two
     * scorings of one run, runs on different datasets, or no case scored by all; 404 for an unknown scoring; 409 for
     * one that is not completed.
     */
    EvalComparisonVO compare(List<UUID> scoringIds);

}
