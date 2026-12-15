package com.thinkxecai.rag.retrieval;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.IntFunction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** Hand-computed lists (spec knowledge-retrieval, ADR 087). */
class ReciprocalRankFusionTest {

    private final ReciprocalRankFusion fusion = new ReciprocalRankFusion();

    // Scenario: A section in both lists rises
    @Test
    void aSectionInBothListsRises() {
        List<RetrievedChunk> fused = fusion.fuse(List.of(dense("A", "B", "C"), keyword("C", "D")));

        assertThat(fused).extracting(RetrievedChunk::title).containsExactly("C", "A", "B", "D");
        assertThat(fused).extracting(RetrievedChunk::rank).containsExactly(1, 2, 3, 4);
        assertThat(score(fused.get(0))).isCloseTo(1.0 / 63 + 1.0 / 61, within(1e-12));
        assertThat(score(fused.get(1))).isCloseTo(1.0 / 61, within(1e-12));
        assertThat(score(fused.get(2))).isCloseTo(1.0 / 62, within(1e-12));
        assertThat(score(fused.get(3))).isCloseTo(1.0 / 62, within(1e-12));
    }

    // Scenario: Equal scores put the first list first
    @Test
    void equalScoresPutTheFirstListFirst() {
        assertThat(fusion.fuse(List.of(dense("A", "B"), keyword("C", "D")))).extracting(RetrievedChunk::title)
                .containsExactly("A", "C", "B", "D");
    }

    // Scenario: Both ranks are kept
    @Test
    void bothRanksAreKeptWhicheverListComesFirst() {
        Provenance denseFirst = fusion.fuse(List.of(dense("A", "B", "C"), keyword("C"))).get(0).provenance();
        Provenance keywordFirst = fusion.fuse(List.of(keyword("C"), dense("A", "B", "C"))).get(0).provenance();

        assertThat(denseFirst).isEqualTo(new Provenance(3, 1, 1.0 / 63 + 1.0 / 61, null));
        assertThat(keywordFirst.denseRank()).isEqualTo(3);
        assertThat(keywordFirst.keywordRank()).isEqualTo(1);
    }

    @Test
    void aSectionOfOneListHasOnlyThatRankAndKeepsItsFields() {
        RetrievedChunk found = dense("A").get(0);

        assertThat(fusion.fuse(List.of(List.of(found), List.of()))).containsExactly(new RetrievedChunk(
                found.chunkId(), found.documentId(), found.kbId(), "A", "Content of A", "guide.md", "kb", 1,
                new Provenance(1, null, 1.0 / 61, null)));
    }

    @Test
    void emptyListsFuseToAnEmptyList() {
        assertThat(fusion.fuse(List.of(List.of(), List.of()))).isEmpty();
    }

    private static double score(RetrievedChunk section) {
        return section.provenance().fusedScore();
    }

    static List<RetrievedChunk> dense(String... titles) {
        return ranked(Provenance::dense, titles);
    }

    static List<RetrievedChunk> keyword(String... titles) {
        return ranked(Provenance::keyword, titles);
    }

    /** One section per title, ranked from 1; the same title is the same section in every list. */
    private static List<RetrievedChunk> ranked(IntFunction<Provenance> provenance, String... titles) {
        List<RetrievedChunk> sections = new ArrayList<>();
        for (String title : titles) {
            int rank = sections.size() + 1;
            UUID id = UUID.nameUUIDFromBytes(title.getBytes(StandardCharsets.UTF_8));
            sections.add(new RetrievedChunk(id, id, id, title, "Content of " + title, "guide.md", "kb", rank,
                    provenance.apply(rank)));
        }
        return sections;
    }

}
