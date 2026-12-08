/**
 * Retrieval metrics (ADR 079): each scores one case's ranked sections against the sections its evidence aligned to,
 * at one k, with no model call. A new metric is one new {@link com.thinkxecai.evaluation.metric.RetrievalMetric}
 * bean.
 */
package com.thinkxecai.evaluation.metric;
