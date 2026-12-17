package com.thinkxecai.benchmark;

import java.util.List;
import java.util.Map;

/**
 * A benchmark release that passed every check of {@link ReleaseReader}: everything the import needs, read once, so
 * the files are not read again after their hashes were checked.
 *
 * @param manifestSha256 the SHA-256 of the release manifest, recorded with the dataset
 * @param corpora        by corpus name
 * @param chunkIndex     the chunk index by evidence id
 * @param cases          in the order of the case file
 * @param records        the files with the business and runtime records
 */
public record Release(
        String releaseId,
        String manifestSha256,
        List<Corpus> corpora,
        Map<String, IndexChunk> chunkIndex,
        List<BenchmarkCase> cases,
        RecordFiles records) {

    /** A corpus folder: its documents, by path, and the search tool name the chunk index gives them. */
    public record Corpus(String name, String toolName, List<Document> documents) {
    }

    /**
     * A Markdown document of a corpus, with its path in the release, its {@code doc_id} as the chunk index gives it,
     * and its checked bytes.
     */
    public record Document(String path, String docId, String fileName, byte[] content) {
    }
}
