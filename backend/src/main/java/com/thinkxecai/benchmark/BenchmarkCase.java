package com.thinkxecai.benchmark;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * One question of a benchmark release, read and checked, before it is stored as an {@code eval_case}. JSON-valued
 * fields are JSON text: assertions as {@code [{assertionId, text}]}, the rest as the release wrote them.
 *
 * @param documentEvidence the {@code doc:} evidence ids, aligned to chunks later
 * @param recordEvidence   every other evidence id (structured, runtime, negative), kept as it is
 * @param conversation     the multi-turn script, or null for a single-turn case
 * @param sourceRecord     the whole record as read
 */
public record BenchmarkCase(
        String externalId,
        String question,
        String questionType,
        int difficulty,
        String split,
        OffsetDateTime asOf,
        String apiVersionContext,
        String referenceAnswer,
        String requiredAssertions,
        String negativeAssertions,
        String requiredTools,
        String expectedHops,
        String forbiddenShortcuts,
        String conversation,
        List<String> documentEvidence,
        List<String> recordEvidence,
        String sourceRecord) {
}
