package com.thinkxecai.rag.retrieval;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/** Calls the real re-ranker at the configured address (needs the {@code reranker} service healthy, ADR 086). */
@Tag("external")
@SpringBootTest
class RerankerExternalTest {

    @Autowired
    private Reranker reranker;

    @Test
    void theSectionThatAnswersTheQuestionComesFirstInBothLanguages() {
        List<RetrievedChunk> candidates = List.of(
                section("Opening hours", "The office is open from nine to five on weekdays."),
                section("密码重置", "在登录页点击“忘记密码”，按邮件中的链接设置新密码。"),
                section("Backups", "A backup of the database is made every night at two."));

        assertThat(reranker.rerank("忘记密码怎么办？", candidates, 1)).extracting(RetrievedChunk::title)
                .containsExactly("密码重置");
        List<RetrievedChunk> english = reranker.rerank("When is the database backed up?", candidates, 3);
        assertThat(english).extracting(RetrievedChunk::title).first().isEqualTo("Backups");
        assertThat(english).extracting(chunk -> chunk.provenance().rerankScore())
                .allSatisfy(score -> assertThat(score).isBetween(0.0, 1.0))
                .isSortedAccordingTo((a, b) -> Double.compare(b, a));
    }

    /** Two lists of 50 that share nothing: the most the service is set up for, plus a long and an empty section. */
    @Test
    void aHundredCandidatesFitInOneRequest() {
        List<RetrievedChunk> candidates = IntStream.range(0, 100)
                .mapToObj(i -> section("Section " + i, i == 0 ? "" : "Some text. ".repeat(i == 1 ? 4000 : 20)))
                .toList();

        assertThat(reranker.rerank("Which section is this?", candidates, 100)).hasSize(100)
                .extracting(RetrievedChunk::chunkId)
                .containsExactlyInAnyOrderElementsOf(candidates.stream().map(RetrievedChunk::chunkId).toList());
    }

    /** Evaluation runs must repeat exactly (ADR 079), so the service scores each text alone (ADR 087). */
    @Test
    void theSameRequestAlwaysGetsTheSameScores() {
        List<RetrievedChunk> candidates = IntStream.range(0, 30)
                .mapToObj(i -> section("Section " + i, "A refund reaches the card within days. ".repeat(1 + i * 7 % 20)))
                .toList();
        List<RetrievedChunk> first = reranker.rerank("How long does a refund take?", candidates, 30);

        for (int call = 0; call < 20; call++) {
            assertThat(reranker.rerank("How long does a refund take?", candidates, 30)).isEqualTo(first);
        }
    }

    private static RetrievedChunk section(String title, String content) {
        return new RetrievedChunk(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), title, List.of(), content,
                "guide.md", "kb", 1, Provenance.dense(1), null);
    }

}
