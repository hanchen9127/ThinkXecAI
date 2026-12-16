package com.thinkxecai.rag.mode;

import com.thinkxecai.rag.retrieval.Provenance;
import com.thinkxecai.rag.retrieval.RetrievedChunk;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The block of ADR 069, exactly as the model reads it. */
class RetrievedContextTest {

    // Scenario: Two sections are attached in rank order
    @Test
    void sectionsAreNumberedByRankWithTheirSource() {
        String attached = RetrievedContext.attach("How do I install it?", List.of(
                chunk(1, "Database setup", "Run the init script.", "install.md", "Product docs"),
                chunk(2, "Ports", "It listens on 5433.", "network.md", "Ops notes")));

        assertThat(attached).isEqualTo("""
                How do I install it?

                Retrieved context:

                [1] Database setup
                (from: install.md, knowledge base: Product docs)
                Run the init script.

                [2] Ports
                (from: network.md, knowledge base: Ops notes)
                It listens on 5433.""");
    }

    // Scenario: No match is said
    @Test
    void noSectionsSaySoAfterTheHeading() {
        assertThat(RetrievedContext.attach("Hello", List.of())).isEqualTo("""
                Hello

                Retrieved context:

                No matching sections were found in your knowledge bases.""");
    }

    @Test
    void aSectionWithoutContentEndsAtItsSource() {
        assertThat(RetrievedContext.attach("Q", List.of(chunk(1, "Empty", "", "a.md", "KB"))))
                .endsWith("[1] Empty\n(from: a.md, knowledge base: KB)");
    }

    private static RetrievedChunk chunk(int rank, String title, String content, String document, String kb) {
        return new RetrievedChunk(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), title, List.of(),
                content, document, kb, rank, Provenance.dense(rank), null);
    }

}
