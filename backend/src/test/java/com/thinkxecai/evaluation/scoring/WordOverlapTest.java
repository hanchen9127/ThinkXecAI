package com.thinkxecai.evaluation.scoring;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Word overlap on statements whose character pairs are counted by hand. */
class WordOverlapTest {

    // Eight distinct pairs: ab bc cd de ef fg gh hi.
    private static final String STATEMENT = "abcdefghi";

    // Scenario: Half of the pairs
    @Test
    void halfOfTheDistinctPairsSupportsTheStatement() {
        assertThat(WordOverlap.pairs(STATEMENT)).hasSize(8);

        assertThat(WordOverlap.supports("ab-cd-ef-gh", STATEMENT)).isTrue();
        assertThat(WordOverlap.supports("ab-cd-ef", STATEMENT)).isFalse();
    }

    @Test
    void theWholeStatementIsFoundWithoutItsWhitespace() {
        assertThat(WordOverlap.supports("It is abc\u00a0de f, as stated.", "a bcdef")).isTrue();
        assertThat(WordOverlap.supports("xyz", "x y z")).isTrue();
        assertThat(WordOverlap.squeezed("a\u00a0b c\td\ne")).isEqualTo("abcde");
    }

    @Test
    void pairsAreDistinctAndCountedByCodePoint() {
        assertThat(WordOverlap.pairs("aaaa")).containsExactly("aa");
        assertThat(WordOverlap.pairs("a\uD83D\uDE00b")).hasSize(2);
        assertThat(WordOverlap.supports("aa", "aaaab")).isTrue();
    }

    @Test
    void aPairIsCaseSensitive() {
        assertThat(WordOverlap.supports("AB-CD-EF-GH", STATEMENT)).isFalse();
    }

    @Test
    void aStatementWithoutTextOrPairsIsNotSupportedUnlessFound() {
        assertThat(WordOverlap.supports("anything", " ")).isFalse();
        assertThat(WordOverlap.supports(null, "a")).isFalse();
        assertThat(WordOverlap.supports("bab", "a")).isTrue();
        assertThat(WordOverlap.supports("b", "a")).isFalse();
    }

}
