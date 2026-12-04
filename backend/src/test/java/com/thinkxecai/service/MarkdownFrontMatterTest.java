package com.thinkxecai.service;

import com.thinkxecai.exception.FrontMatterException;
import com.thinkxecai.model.MarkdownSection;
import com.thinkxecai.model.ParsedMarkdown;
import com.thinkxecai.service.impl.MarkdownParserServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigInteger;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;

/** A leading YAML block read as the document's front matter (ADR 075, spec document-ingestion). */
class MarkdownFrontMatterTest {

    private final MarkdownParserService parser = new MarkdownParserServiceImpl();

    // Scenario: Front matter is kept and appears in no chunk
    @Test
    void frontMatterIsKeptAndAppearsInNoSection() {
        ParsedMarkdown parsed = parser.parse("---\ndoc_id: GUIDE-1\ndoc_type: guide\n---\n\n# Intro\nA line.\n");

        assertThat(parsed.frontMatter().values()).containsExactly(entry("doc_id", "GUIDE-1"), entry("doc_type", "guide"));
        assertThat(parsed.frontMatter().docId()).isEqualTo("GUIDE-1");
        assertThat(parsed.sections()).singleElement().satisfies(section -> {
            assertThat(section.title()).isEqualTo("Intro");
            assertThat(section.content()).isEqualTo("A line.");
            assertThat(section.sectionNo()).isEqualTo(1);
        });
    }

    // Scenario: Front matter starts no section
    @Test
    void frontMatterStartsNoSection() {
        // Without the extension, the closing --- would make the YAML lines a setext heading.
        List<MarkdownSection> sections = parser.parse("---\na: 1\nb: 2\n---\n# A\nx").sections();

        assertThat(sections).extracting(MarkdownSection::title).containsExactly("A");
    }

    @Test
    void aBlockMayCloseWithThreeDots() {
        ParsedMarkdown parsed = parser.parse("---\ndoc_id: X\n...\n# Intro\nx");

        assertThat(parsed.frontMatter().docId()).isEqualTo("X");
        assertThat(parsed.sections()).extracting(MarkdownSection::title).containsExactly("Intro");
    }

    // Scenario: A document without front matter is ingested as before
    @Test
    void aDocumentWithoutFrontMatterHasNone() {
        ParsedMarkdown parsed = parser.parse("# Intro\nx");

        assertThat(parsed.frontMatter()).isNull();
        assertThat(parsed.sections()).extracting(MarkdownSection::title).containsExactly("Intro");
    }

    // Scenario: An empty block is accepted without metadata
    @ParameterizedTest
    @ValueSource(strings = {"---\n---\n# Intro\nA line.", "---\n# only a comment\n---\n# Intro\nA line."})
    void anEmptyBlockIsAcceptedWithoutMetadata(String markdown) {
        ParsedMarkdown parsed = parser.parse(markdown);

        assertThat(parsed.frontMatter()).isNull();
        assertThat(parsed.sections()).extracting(MarkdownSection::title).containsExactly("Intro");
    }

    // Scenario: A thematic break later in the document is Markdown
    @Test
    void aThematicBreakLaterInTheDocumentIsMarkdown() {
        ParsedMarkdown parsed = parser.parse("# Intro\nbefore\n\n---\n\nafter");

        assertThat(parsed.frontMatter()).isNull();
        assertThat(parsed.sections()).singleElement()
                .extracting(MarkdownSection::content).isEqualTo("before\n\n---\n\nafter");
    }

    @Test
    void aByteOrderMarkAndWindowsLineEndingsDoNotHideTheBlock() {
        ParsedMarkdown parsed = parser.parse("﻿---\r\ndoc_id: X\r\n---\r\n# Intro\r\nx");

        assertThat(parsed.frontMatter().docId()).isEqualTo("X");
        assertThat(parsed.sections()).extracting(MarkdownSection::title).containsExactly("Intro");
    }

    // Scenario: A quoted and an unquoted date mean the same date
    @Test
    void aQuotedAndAnUnquotedDateMeanTheSameDate() {
        Map<String, Object> quoted = frontMatter("effective_from: \"2026-01-05\"");
        Map<String, Object> unquoted = frontMatter("effective_from: 2026-01-05");

        assertThat(quoted).containsExactly(entry("effective_from", "2026-01-05"));
        assertThat(unquoted).isEqualTo(quoted);
    }

    @Test
    void anEffectiveDateMayBeNull() {
        assertThat(frontMatter("effective_from: 2026-01-05\neffective_to: null"))
                .containsEntry("effective_to", null);
    }

    // Scenario: All supported API versions are accepted
    @Test
    void allSupportedApiVersionsAreAccepted() {
        assertThat(frontMatter("api_versions: all_supported")).containsEntry("api_versions", "all_supported");
        assertThat(frontMatter("api_versions: [\"2026-01-01\", \"2026-04-01\"]"))
                .containsEntry("api_versions", List.of("2026-01-01", "2026-04-01"));
    }

    @Test
    void listKeysAcceptAnEmptyList() {
        assertThat(frontMatter("supersedes: []\nerror_codes: []"))
                .containsEntry("supersedes", List.of()).containsEntry("error_codes", List.of());
    }

    // Scenario: Other keys are kept as written
    @Test
    void otherKeysAreKeptAsWritten() {
        Map<String, Object> values = frontMatter("owner: docs-team\npages: 12\ntags: [setup, install]\nreviewed: 2026-02-01");

        assertThat(values).containsExactly(
                entry("owner", "docs-team"),
                entry("pages", 12),
                entry("tags", List.of("setup", "install")),
                entry("reviewed", "2026-02-01"));
    }

    // Scenario: YAML that does not parse is refused
    @Test
    void yamlThatDoesNotParseIsRefusedWithItsLine() {
        assertRefused("---\ndoc_id: GUIDE-1\ndoc_type: [guide\n---\n# Intro", "front matter is not valid YAML (line 3)");
    }

    @Test
    void aRepeatedKeyIsRefusedWithItsLine() {
        assertRefused("---\ndoc_id: A\ndoc_type: guide\ndoc_id: B\n---\n# Intro", "front matter is not valid YAML (line 4)");
    }

    @Test
    void manyAliasesAreRefused() {
        assertRefused("---\na: &a [x]\nb: [*a, *a, *a, *a, *a, *a, *a, *a, *a, *a, *a]\n---\n# Intro",
                "front matter is not valid YAML");
    }

    // Scenario: A block that is not a map is refused
    @ParameterizedTest
    @ValueSource(strings = {"---\nMeeting notes\n---\n# Intro", "---\n- x\n- y\n---\n# Intro"})
    void aBlockThatIsNotAMapIsRefused(String markdown) {
        assertRefused(markdown, "front matter must be key: value pairs");
    }

    @Test
    void aKeyThatIsNotTextIsRefused() {
        assertRefused("---\n1: x\n---\n# Intro", "front matter keys must be text");
    }

    // Scenario: A first line never closed is refused
    @Test
    void aFirstLineNeverClosedIsRefused() {
        assertRefused("---\n# Intro\ntext\n", "front matter is not closed");
    }

    @Test
    void aFileThatIsOnlyTheOpeningLineIsRefused() {
        assertRefused("---", "front matter is not closed");
        assertRefused("---\n", "front matter is not closed");
    }

    @Test
    void aClosingLineMayEndInSpaces() {
        assertThat(parser.parse("---\ndoc_id: X\n---  \n# Intro\nx").frontMatter().docId()).isEqualTo("X");
    }

    @Test
    void anOpeningLineWithTextIsRefusedAsSuch() {
        assertRefused("--- notes\ndoc_id: X\n---\n# Intro\nx", "front matter's opening line must be --- alone");
    }

    @Test
    void aDocIdMayHaveAtMost200Characters() {
        assertThat(frontMatter("doc_id: " + "x".repeat(200))).containsKey("doc_id");
        assertRefused("---\ndoc_id: " + "x".repeat(201) + "\n---\n# Intro",
                "front matter: doc_id must be at most 200 characters");
    }

    @Test
    void aNumberMayHaveAtMost1000Digits() {
        assertThat(frontMatter("big: 12345678901234567890\nlong: !!int " + "9".repeat(1000)))
                .containsEntry("big", new BigInteger("12345678901234567890"));
        assertRefused("---\nn: !!int -" + "9".repeat(1001) + "\n---\n# Intro",
                "front matter numbers must have at most 1000 digits");
    }

    @Test
    void aClosingLineWithTextIsRefusedAsSuch() {
        assertRefused("---\ndoc_id: X\n--- end\n# Intro\nx", "front matter's closing line must be --- or ... alone");
    }

    // PostgreSQL's jsonb refuses U+0000; a YAML escape writes it without a NUL byte in the file.
    @ParameterizedTest
    @ValueSource(strings = {"note: \"a\\0b\"", "doc_id: \"A\\x00\"", "\"k\\u0000\": x", "tags: [\"a\\0\"]",
            "outer: {inner: \"a\\0\"}"})
    void aNulCharacterAnywhereIsRefused(String yaml) {
        assertRefused("---\n" + yaml + "\n---\n# Intro", "front matter must not contain NUL characters");
    }

    @ParameterizedTest
    @ValueSource(strings = {"outer: {~: 1}", "outer: {1: x}", "list: [{null: x}]"})
    void aNestedKeyThatIsNotTextIsRefused(String yaml) {
        assertRefused("---\n" + yaml + "\n---\n# Intro", "front matter keys must be text");
    }

    @ParameterizedTest
    @ValueSource(strings = {"seen: !!timestamp 2026-01-01", "data: !!binary aGk=", "set: !!set {a, b}"})
    void aValueJsonCannotHoldIsRefused(String yaml) {
        assertRefused("---\n" + yaml + "\n---\n# Intro", "front matter values must be text, numbers");
    }

    // Each was a 500 (PR #28 review, round 3): SnakeYAML's constructors throw these as plain runtime exceptions.
    @ParameterizedTest
    @ValueSource(strings = {"n: !!int abc", "n: !!int 1.5", "n: !!float abc", "n: !!binary a", "n: !!set [1]",
            "m: {k: [!!int x]}"})
    void anExplicitTagItsValueDoesNotFitIsRefused(String yaml) {
        // The whole message: the exception's own text (class names, the value itself) is not passed on.
        assertThatThrownBy(() -> parser.parse("---\n" + yaml + "\n---\n# Intro"))
                .isInstanceOf(FrontMatterException.class)
                .hasMessage("front matter is not valid YAML: a tagged value does not fit its tag");
    }

    @Test
    void numbersBooleansAndNestedValuesAreKept() {
        assertThat(frontMatter("n: 1.5\nb: true\nnested: {a: [1, x]}"))
                .containsEntry("n", 1.5).containsEntry("b", true)
                .containsEntry("nested", Map.of("a", List.of(1, "x")));
    }

    // Scenario: A known key of the wrong type is refused
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "effective_from: soon        | effective_from must be a date (yyyy-MM-dd)",
            "effective_from: 2026-1-5    | effective_from must be a date (yyyy-MM-dd)",
            "effective_to: 2026-02-30    | effective_to must be a date (yyyy-MM-dd)",
            "effective_from: 0000-01-01  | effective_from must be a date (yyyy-MM-dd)",
            "error_codes: E-1001         | error_codes must be a list of text",
            "error_codes: [E-1, 7]       | error_codes must be a list of text",
            "product_areas: payments     | product_areas must be a list of text",
            "api_versions: latest        | api_versions must be a list of text or all_supported",
            "doc_id: [GUIDE-1]           | doc_id must be text",
            "doc_type: 12                | doc_type must be text",
            "doc_id:                     | doc_id must be text"})
    void aKnownKeyOfTheWrongTypeIsRefused(String line, String message) {
        assertRefused("---\n" + line + "\n---\n# Intro", "front matter: " + message);
    }

    private Map<String, Object> frontMatter(String yaml) {
        return parser.parse("---\n" + yaml + "\n---\n# Intro\nx").frontMatter().values();
    }

    private void assertRefused(String markdown, String message) {
        assertThatThrownBy(() -> parser.parse(markdown))
                .isInstanceOf(FrontMatterException.class)
                .hasMessageStartingWith(message);
    }

}
