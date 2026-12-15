/**
 * How to retrieve (ADR 070, level 1): retrieval strategies, the pipeline stages they are built from, and
 * their registry. A strategy turns a query into ranked sections and knows nothing about agents or runs;
 * the modes in {@code com.thinkxecai.rag.mode} decide when a run uses one.
 * <ul>
 *   <li>Strategies: {@link RetrievalStrategy} ({@link NaiveRetrieval}, {@link HybridRetrieval}), found by name in
 *       {@link RetrievalStrategyRegistry}.</li>
 *   <li>Search, the first stage: {@link Retriever} ({@link DenseRetriever}, {@link KeywordRetriever}).</li>
 *   <li>Fusion, merging the searches' lists: {@link Fusion} ({@link ReciprocalRankFusion}).</li>
 *   <li>Re-ranking, the last stage: {@link Reranker} ({@link CrossEncoderReranker}).</li>
 *   <li>What passes between them: {@link RetrievalRequest} with its {@link MetadataFilter} in,
 *       {@link RetrievedChunk}s with their {@link Provenance} out.</li>
 * </ul>
 */
package com.thinkxecai.rag.retrieval;
