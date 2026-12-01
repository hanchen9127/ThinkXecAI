/**
 * How to retrieve (ADR 070, level 1): retrieval strategies, the pipeline stages they are built from, and
 * their registry. A strategy turns a query into ranked sections and knows nothing about agents or runs;
 * the modes in {@code com.thinkxecai.rag.mode} decide when a run uses one.
 */
package com.thinkxecai.rag.retrieval;
