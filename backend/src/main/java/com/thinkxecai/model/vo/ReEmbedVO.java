package com.thinkxecai.model.vo;

/** A finished re-embed: the knowledge base and how many of its chunks were embedded again (ADR 081). */
public record ReEmbedVO(String kbId, int chunks) {
}
