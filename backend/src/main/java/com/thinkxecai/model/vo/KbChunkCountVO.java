package com.thinkxecai.model.vo;

/**
 * A knowledge base a run searched, with its number of chunks when the run started (ADR 079). Also how
 * eval_run.kb_chunk_counts stores them.
 */
public record KbChunkCountVO(String kbId, String kbName, int chunks) {
}
