package com.thinkxecai.benchmark;

/**
 * A row of the release's chunk index: the benchmark's own chunk that a {@code doc:} evidence id names.
 *
 * @param sourcePath its document's path in the release
 * @param corpus  the corpus folder its document is in
 * @param section the heading the chunk starts at, which alignment matches against ThinkXecAI's chunk titles
 */
public record IndexChunk(String evidenceId, String docId, String sourcePath, String corpus, String section, String tool) {
}
