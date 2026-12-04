package com.thinkxecai.service;

import com.thinkxecai.model.MarkdownSection;
import com.thinkxecai.service.impl.MarkdownParserServiceImpl;
import org.assertj.core.api.AbstractListAssert;
import org.assertj.core.api.ObjectAssert;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class MarkdownParserServiceTest {

    private final MarkdownParserService parser = new MarkdownParserServiceImpl();

    @Test
    void keepsTheSectionSourceExactlyAsWritten() {
        String body = """
                Run `mvn test` and see [docs](https://example.com/docs).

                - **one**
                - two

                | Name | Port |
                |------|------|
                | db   | 5433 |
                | api  | 8080 |

                ```java
                int x = 1;
                ```""";

        List<MarkdownSection> sections = parser.parse("# Setup\n\n" + body + "\n\n## Next\ntext\n");

        assertSections(sections).containsExactly(
                tuple("Setup", body),
                tuple("Next", "text"));
    }

    @Test
    void anIndentedCodeBlockThatOpensASectionKeepsItsIndentation() {
        String body = "    mvn test\n    mvn package\n\nThen run it.";

        // blank lines (also ones holding only spaces) before the content and whitespace after it are dropped
        assertSections(parser.parse("# Build\n\n  \n" + body + "  \n\n# Next\ntext")).containsExactly(
                tuple("Build", body),
                tuple("Next", "text"));
    }

    @Test
    void everyHeadingLevelStartsASectionThatEndsAtTheNextHeading() {
        List<MarkdownSection> sections = parser.parse("""
                # A
                a
                ### C
                c
                ## B
                b
                """);

        assertSections(sections).containsExactly(
                tuple("A", "a"),
                tuple("C", "c"),
                tuple("B", "b"));
    }

    @Test
    void titlesArePlainTextWithoutInlineMarkup() {
        List<MarkdownSection> sections = parser.parse("## **Bold** [link](https://example.com) `code` #\nx");

        assertThat(sections).extracting(MarkdownSection::title).containsExactly("Bold link code");
    }

    @Test
    void setextHeadingsStartSections() {
        List<MarkdownSection> sections = parser.parse("Title\n=====\nbody\n\nSub\n---\nmore");

        assertSections(sections).containsExactly(
                tuple("Title", "body"),
                tuple("Sub", "more"));
    }

    // Scenario: A title over several lines becomes one line (ADR 075)
    @Test
    void aTitleOverSeveralLinesBecomesOneLine() {
        List<MarkdownSection> sections = parser.parse("Install\non Linux\n===\nbody");

        assertThat(sections).singleElement().satisfies(section -> {
            assertThat(section.title()).isEqualTo("Install on Linux");
            assertThat(section.headingPath()).containsExactly("Install on Linux");
            assertThat(section.content()).isEqualTo("body");
        });
    }

    // Scenario: Sections are numbered and nested by level (ADR 075)
    @Test
    void sectionsAreNumberedAndNestedByLevel() {
        List<MarkdownSection> sections = parser.parse("""
                # Guide
                g
                ## Install
                i
                ### Linux
                l
                ## Usage
                u
                """);

        assertThat(sections).extracting(MarkdownSection::sectionNo).containsExactly(1, 2, 3, 4);
        assertThat(sections).extracting(MarkdownSection::headingPath).containsExactly(
                List.of("Guide"),
                List.of("Guide", "Install"),
                List.of("Guide", "Install", "Linux"),
                List.of("Guide", "Usage"));
    }

    @Test
    void aHeadingOfAHigherLevelClosesEveryDeeperOne() {
        List<MarkdownSection> sections = parser.parse("# A\na\n## B\nb\n### C\nc\n# D\nd\n## E\ne");

        assertThat(sections).extracting(MarkdownSection::headingPath).containsExactly(
                List.of("A"), List.of("A", "B"), List.of("A", "B", "C"), List.of("D"), List.of("D", "E"));
    }

    // Scenario: A skipped level leaves no gap (ADR 075)
    @Test
    void aSkippedLevelLeavesNoGap() {
        List<MarkdownSection> sections = parser.parse("# Guide\ng\n### Notes\nn");

        assertThat(sections).extracting(MarkdownSection::headingPath).containsExactly(
                List.of("Guide"), List.of("Guide", "Notes"));
    }

    @Test
    void aDocumentStartingBelowLevelOneNestsFromItsFirstHeading() {
        List<MarkdownSection> sections = parser.parse("## A\na\n### B\nb\n## C\nc");

        assertThat(sections).extracting(MarkdownSection::headingPath).containsExactly(
                List.of("A"), List.of("A", "B"), List.of("C"));
    }

    // Scenario: A heading without text is not counted (ADR 075)
    @Test
    void aHeadingWithoutTextIsNotCounted() {
        List<MarkdownSection> sections = parser.parse("# A\na\n#\norphan\n## B\nb");

        assertThat(sections).extracting(MarkdownSection::title, MarkdownSection::sectionNo, MarkdownSection::headingPath)
                .containsExactly(tuple("A", 1, List.of("A")), tuple("B", 2, List.of("A", "B")));
    }

    @Test
    void headingsWithoutTextAreSkippedTogetherWithTheirContent() {
        List<MarkdownSection> sections = parser.parse("# A\na\n#\norphan\n##   \nalso orphan\n# B\nb");

        assertSections(sections).containsExactly(
                tuple("A", "a"),
                tuple("B", "b"));
    }

    @Test
    void aHeadingWithoutContentHasEmptyContent() {
        assertSections(parser.parse("# A\n\n# B")).containsExactly(
                tuple("A", ""),
                tuple("B", ""));
    }

    @Test
    void textBeforeTheFirstHeadingBelongsToNoSection() {
        assertSections(parser.parse("intro\n\n# A\na")).containsExactly(tuple("A", "a"));
    }

    @Test
    void aDocumentWithoutHeadingsHasNoSections() {
        assertThat(parser.parse("just text\n\n- and a list")).isEmpty();
        assertThat(parser.parse("")).isEmpty();
    }

    @Test
    void headingSyntaxInsideCodeBlocksAndQuotesIsContentNotABoundary() {
        String body = "```\n# not a heading\n```\n\n> # quoted heading";

        assertSections(parser.parse("# A\n" + body + "\n# B\nb")).containsExactly(
                tuple("A", body),
                tuple("B", "b"));
    }

    @Test
    void headingsInsideListItemsAreContentNotABoundary() {
        String body = "- step one\n  # inside the list item\n- step two";

        assertSections(parser.parse("# A\n" + body + "\n# B\nb")).containsExactly(
                tuple("A", body),
                tuple("B", "b"));
    }

    @Test
    void windowsAndOldMacLineEndingsBecomeLineFeeds() {
        assertSections(parser.parse("# A\r\nline 1\r\nline 2\r\n# B\rx\ry")).containsExactly(
                tuple("A", "line 1\nline 2"),
                tuple("B", "x\ny"));
    }

    @Test
    void aByteOrderMarkDoesNotHideTheFirstHeading() {
        assertSections(parser.parse("﻿# A\na")).containsExactly(tuple("A", "a"));
    }

    /** The sections' titles and contents, for the tests about cutting; numbers and paths are tested on their own. */
    private static AbstractListAssert<?, List<? extends Tuple>, Tuple, ObjectAssert<Tuple>> assertSections(
            List<MarkdownSection> sections) {
        return assertThat(sections).extracting(MarkdownSection::title, MarkdownSection::content);
    }

}
