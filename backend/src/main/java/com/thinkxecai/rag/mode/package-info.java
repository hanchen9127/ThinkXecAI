/**
 * How an agent gets knowledge (ADR 070, level 2): RAG modes, their registry, and the context block a fixed
 * retrieval attaches to the question (ADR 069). A mode decides whether a run retrieves before its first
 * Think and with which strategy, which retrieval tools the model gets, and its part of the instructions.
 * <p>
 * Depends on {@code com.thinkxecai.rag.retrieval} and Spring AI; never the reverse, and never on
 * {@code com.thinkxecai.agent}: a mode's retrieval tools are plain Spring AI tool callbacks.
 */
package com.thinkxecai.rag.mode;
