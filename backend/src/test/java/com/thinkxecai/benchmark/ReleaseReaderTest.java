package com.thinkxecai.benchmark;

import com.thinkxecai.exception.BizException;
import com.thinkxecai.service.impl.MarkdownParserServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

class ReleaseReaderTest {

    private static final String DOCUMENT = "data/knowledge/guides/FX-DOC-006_reporting_damage.md";
    private static final MarkdownParserServiceImpl MARKDOWN = new MarkdownParserServiceImpl();

    @TempDir
    private Path temp;

    private Path release;

    @BeforeEach
    void copyTheFixture() {
        release = BenchmarkFixture.copyTo(temp.resolve("release"));
    }

    @Test
    void anIntactReleaseIsRead() throws IOException {
        Release read = ReleaseReader.read(release, MARKDOWN);

        assertThat(read.releaseId()).isEqualTo(BenchmarkFixture.RELEASE_ID);
        assertThat(read.manifestSha256())
                .isEqualTo(Files.readString(release.resolve(BenchmarkFixture.CHECKSUM)).split("\\s+")[0]);
        assertThat(read.corpora()).extracting(Release.Corpus::name, Release.Corpus::toolName, c -> c.documents().size())
                .containsExactly(tuple("api_reference", "search_api_reference", 2), tuple("changelog", "search_changelog", 2),
                        tuple("guides", "search_guides", 2), tuple("policies", "search_policies", 2),
                        tuple("tickets", "search_tickets", 2));
        Release.Document document = read.corpora().get(2).documents().get(1);
        assertThat(document.path()).isEqualTo(DOCUMENT);
        assertThat(document.fileName()).isEqualTo("FX-DOC-006_reporting_damage.md");
        assertThat(document.docId()).isEqualTo("FX-DOC-006");
        assertThat(document.content()).isEqualTo(Files.readAllBytes(release.resolve(DOCUMENT)));
        assertThat(read.chunkIndex()).hasSize(30);
        assertThat(read.chunkIndex().get("doc:FX-DOC-006#c003"))
                .isEqualTo(new IndexChunk("doc:FX-DOC-006#c003", "FX-DOC-006", DOCUMENT, "guides", "What happens next",
                        "search_guides"));
        assertThat(read.cases()).extracting(BenchmarkCase::externalId)
                .containsExactly("FX-Q-001", "FX-Q-002", "FX-Q-003", "FX-Q-004", "FX-Q-005", "FX-Q-006", "FX-Q-007",
                        "FX-Q-008");
    }

    @Test
    void aChangedDocumentIsRefused() throws IOException {
        append(DOCUMENT, "One more line.\n");

        assertRefused(DOCUMENT + " does not match its hash in the release manifest");
    }

    @Test
    void aChangedManifestIsRefused() throws IOException {
        Path manifest = release.resolve(BenchmarkFixture.MANIFEST);
        Files.writeString(manifest, Files.readString(manifest).replace("\"frozen\"", "\"draft\""));

        assertRefused(BenchmarkFixture.MANIFEST + " does not match " + BenchmarkFixture.CHECKSUM);
    }

    @Test
    void aMissingChecksumFileIsRefused() throws IOException {
        Files.delete(release.resolve(BenchmarkFixture.CHECKSUM));

        assertRefused(BenchmarkFixture.CHECKSUM + " is missing");
    }

    @Test
    void aDocumentWithoutAListedHashIsRefused() throws IOException {
        Files.writeString(release.resolve("data/knowledge/guides/FX-DOC-099_extra.md"), "# Extra\n\nText.\n");
        BenchmarkFixture.rehash(release);

        assertRefused("data/knowledge/guides/FX-DOC-099_extra.md has no hash in the release manifest");
    }

    @Test
    void aListedDocumentThatIsMissingIsRefused() throws IOException {
        Files.delete(release.resolve(DOCUMENT));

        assertRefused(DOCUMENT + " is missing");
    }

    @Test
    void aChangedCaseFileIsRefused() throws IOException {
        append(ReleaseReader.CASES, "\n");

        assertRefused(ReleaseReader.CASES + " does not match its hash in the release manifest");
    }

    @Test
    void aChangedChunkIndexIsRefused() throws IOException {
        append(ReleaseReader.CHUNK_INDEX, "\n");

        assertRefused(ReleaseReader.CHUNK_INDEX + " does not match its hash in the release manifest");
    }

    // Scenario: A changed record file is refused
    @Test
    void aChangedRecordFileIsRefused() throws IOException {
        for (String path : RecordTables.RUNTIME_FILES) {
            BenchmarkFixture.copyTo(release);
            append(path, "\n");
            assertRefused(path + " does not match its hash in the release manifest");
        }
        BenchmarkFixture.copyTo(release);
        BenchmarkFixture.changeRecords(release, "DELETE FROM refunds");
        assertRefused(BenchmarkFixture.RECORDS + " does not match its hash in the release manifest");
    }

    // Scenario: The SQLite file has any name
    @Test
    void theSqliteFileIsFoundByItsEnding() throws IOException {
        byte[] sqlite = Files.readAllBytes(release.resolve(BenchmarkFixture.RECORDS));
        Files.move(release.resolve(BenchmarkFixture.RECORDS), release.resolve("data/generated/canonical/other.sqlite"));
        replaceInManifest("canonical/fixture.sqlite", "canonical/other.sqlite");

        assertThat(ReleaseReader.read(release, MARKDOWN).records().sqlite()).isEqualTo(sqlite);
    }

    // Scenario: No record file, or too many
    @Test
    void aReleaseWithoutOneSqliteFileIsRefused() throws IOException {
        Files.copy(release.resolve(BenchmarkFixture.RECORDS), release.resolve("data/generated/canonical/other.sqlite"));
        addToManifest("data/generated/canonical/other.sqlite");
        assertRefused(BenchmarkFixture.MANIFEST + " lists more than one .sqlite file directly under "
                + "data/generated/canonical/: [data/generated/canonical/fixture.sqlite, data/generated/canonical/other.sqlite]");

        BenchmarkFixture.copyTo(release);
        // A SQLite file anywhere else, such as beside the audit journal, is not the release's record file.
        Files.createDirectories(release.resolve("data/generated/canonical/audit"));
        Files.move(release.resolve(BenchmarkFixture.RECORDS),
                release.resolve("data/generated/canonical/audit/fixture.sqlite"));
        replaceInManifest("canonical/fixture.sqlite", "canonical/audit/fixture.sqlite");
        assertRefused(BenchmarkFixture.MANIFEST + " lists no .sqlite file directly under data/generated/canonical/");
    }

    @Test
    void aSqlitePathAFileSystemCouldReadOutsideTheFolderIsNotTheRecordFile() throws IOException {
        com.fasterxml.jackson.databind.JsonNode manifest = new com.fasterxml.jackson.databind.ObjectMapper().readTree(
                Files.readString(release.resolve(BenchmarkFixture.MANIFEST))
                        .replace("canonical/fixture.sqlite", "canonical/..\\\\fixture.sqlite"));
        BenchmarkFixture.writeManifest(release, manifest);

        assertRefused(BenchmarkFixture.MANIFEST + " lists no .sqlite file directly under data/generated/canonical/");
    }

    // Scenario: No record file, or too many
    @Test
    void aMissingRuntimeFileIsRefused() throws IOException {
        for (String path : RecordTables.RUNTIME_FILES) {
            BenchmarkFixture.copyTo(release);
            Files.delete(release.resolve(path));
            assertRefused(path + " is missing");
        }
    }

    @Test
    void noManifestIsRefused() throws IOException {
        Files.delete(release.resolve(BenchmarkFixture.MANIFEST));

        assertRefused("no release_manifest.json under data/releases");
    }

    @Test
    void twoManifestsAreRefused() throws IOException {
        Path other = release.resolve("data/releases/other-release");
        Files.createDirectories(other);
        Files.copy(release.resolve(BenchmarkFixture.MANIFEST), other.resolve("release_manifest.json"));

        assertThatThrownBy(() -> ReleaseReader.read(release, MARKDOWN)).isInstanceOf(BizException.class)
                .hasMessageContaining("more than one release_manifest.json under data/releases");
    }

    @Test
    void aCorpusWithTwoToolNamesIsRefused() throws IOException {
        Path index = release.resolve(ReleaseReader.CHUNK_INDEX);
        String text = Files.readString(index, StandardCharsets.UTF_8);
        Files.writeString(index, text.replaceFirst("\"tool\": \"search_guides\"", "\"tool\": \"search_manuals\""),
                StandardCharsets.UTF_8);
        BenchmarkFixture.rehash(release);

        assertRefused(ReleaseReader.CHUNK_INDEX
                + " gives corpus guides more than one tool name: [search_guides, search_manuals]");
    }

    @Test
    void aCaseTheEvaluationCannotStoreIsRefusedWithItsLine() throws IOException {
        replaceInCases("\"difficulty\": 3,", "\"difficulty\": 9,");

        assertRefused(ReleaseReader.CASES + " line 3: difficulty must be a whole number from 1 to 5");
    }

    @Test
    void aRepeatedQuestionIdIsRefused() throws IOException {
        replaceInCases("\"FX-Q-002\"", "\"FX-Q-001\"");

        assertRefused(ReleaseReader.CASES + " line 2: question_id is not unique");
    }

    @Test
    void aSourcePathSteppingOutOfTheCorporaIsRefused() throws IOException {
        Path index = release.resolve(ReleaseReader.CHUNK_INDEX);
        Files.writeString(index, Files.readString(index, StandardCharsets.UTF_8).replaceFirst(
                "\"source_path\": \"data/knowledge/policies/", "\"source_path\": \"data/knowledge/../"), StandardCharsets.UTF_8);
        BenchmarkFixture.rehash(release);

        assertRefused(ReleaseReader.CHUNK_INDEX + " line 1: source_path is not a corpus document");
    }

    @ParameterizedTest
    // As JSON text: ..\..\ , C: , each other character Windows refuses in a name, control characters
    @ValueSource(strings = {"..\\\\..\\\\", "C:", "x*", "x?", "x\\\"", "x<", "x>", "x|", "x\\u0001", "x\\u007f"})
    void aSourcePathAFileSystemCouldReadOutsideTheCorporaIsRefused(String step) throws IOException {
        Path index = release.resolve(ReleaseReader.CHUNK_INDEX);
        Files.writeString(index, Files.readString(index, StandardCharsets.UTF_8).replace(
                "\"source_path\": \"data/knowledge/policies/", "\"source_path\": \"data/knowledge/policies/" + step),
                StandardCharsets.UTF_8);
        BenchmarkFixture.rehash(release);

        assertRefused(ReleaseReader.CHUNK_INDEX + " line 1: source_path is not a corpus document");
    }

    @ParameterizedTest
    @ValueSource(strings = {"policies ", "policies."})
    void aCorpusNameEndingInASpaceOrADotIsRefused(String corpus) throws IOException {
        Path index = release.resolve(ReleaseReader.CHUNK_INDEX);
        Files.writeString(index, Files.readString(index, StandardCharsets.UTF_8).replace(
                "\"source_path\": \"data/knowledge/policies/", "\"source_path\": \"data/knowledge/" + corpus + "/"),
                StandardCharsets.UTF_8);
        BenchmarkFixture.rehash(release);

        assertRefused(ReleaseReader.CHUNK_INDEX + " line 1: source_path is not a corpus document");
    }

    @Test
    void theSameDocIdInTwoCorporaIsAccepted() throws IOException {
        // Each corpus is its own knowledge base: tickets' FX-DOC-010 becomes FX-DOC-005, an id guides also has.
        Path index = release.resolve(ReleaseReader.CHUNK_INDEX);
        Files.writeString(index, Files.readString(index, StandardCharsets.UTF_8)
                .replace("\"doc_id\": \"FX-DOC-010\"", "\"doc_id\": \"FX-DOC-005\""), StandardCharsets.UTF_8);
        Path ticket = release.resolve("data/knowledge/tickets/FX-DOC-010_ticket_station_full.md");
        Files.writeString(ticket, Files.readString(ticket, StandardCharsets.UTF_8)
                .replace("doc_id: FX-DOC-010\n", "doc_id: FX-DOC-005\n"), StandardCharsets.UTF_8);
        BenchmarkFixture.rehash(release);

        Release read = ReleaseReader.read(release, MARKDOWN);

        assertThat(read.corpora()).flatExtracting(Release.Corpus::documents)
                .filteredOn(document -> document.docId().equals("FX-DOC-005"))
                .extracting(Release.Document::path)
                .containsExactly("data/knowledge/guides/FX-DOC-005_unlocking_a_bike.md",
                        "data/knowledge/tickets/FX-DOC-010_ticket_station_full.md");
    }

    @Test
    void aDocumentWithoutADocIdInItsFrontMatterIsRefused() throws IOException {
        replaceInDocument("doc_id: FX-DOC-006\n", "");

        assertRefused(DOCUMENT + " has no doc_id in its front matter");
    }

    @Test
    void aDocumentWhoseFrontMatterDocIdDiffersFromTheChunkIndexIsRefused() throws IOException {
        replaceInDocument("doc_id: FX-DOC-006\n", "doc_id: FX-DOC-066\n");

        assertRefused(DOCUMENT + " has doc_id FX-DOC-066 in its front matter, but " + ReleaseReader.CHUNK_INDEX
                + " gives it FX-DOC-006");
    }

    @Test
    void aDocumentWhoseFrontMatterCannotBeReadIsRefusedNamingIt() throws IOException {
        replaceInDocument("doc_type: guide", "doc_type: [guide");

        assertThatThrownBy(() -> ReleaseReader.read(release, MARKDOWN))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(400))
                .hasMessageStartingWith("The benchmark release cannot be imported: " + DOCUMENT + ": front matter");
    }

    @Test
    void aDocumentNestedTooDeeplyToReadIsRefusedNamingIt() throws IOException {
        // 20,000 nested list markers overflow the parser's stack, as in the upload's own test
        append(DOCUMENT, "- ".repeat(20_000) + "x\n");
        BenchmarkFixture.rehash(release);

        assertRefused(DOCUMENT + ": is nested too deeply to read");
    }

    @Test
    void twoDocumentsOfACorpusWithTheSameDocIdAreRefused() throws IOException {
        // FX-DOC-006 becomes FX-DOC-005 in its front matter and in the chunk index, so each check alone passes.
        Path index = release.resolve(ReleaseReader.CHUNK_INDEX);
        Files.writeString(index, Files.readString(index, StandardCharsets.UTF_8)
                .replace("\"doc_id\": \"FX-DOC-006\"", "\"doc_id\": \"FX-DOC-005\""), StandardCharsets.UTF_8);
        replaceInDocument("doc_id: FX-DOC-006\n", "doc_id: FX-DOC-005\n");

        assertRefused("data/knowledge/guides/FX-DOC-005_unlocking_a_bike.md and " + DOCUMENT
                + " have the same doc_id FX-DOC-005");
    }

    @Test
    void aDocumentTheChunkIndexDoesNotKnowIsRefused() throws IOException {
        Files.writeString(release.resolve("data/knowledge/guides/FX-DOC-099_extra.md"), "# Extra\n\nText.\n");
        addToManifest("data/knowledge/guides/FX-DOC-099_extra.md");

        assertRefused(ReleaseReader.CHUNK_INDEX + " has no chunk of data/knowledge/guides/FX-DOC-099_extra.md");
    }

    /** Lists {@code path} in the manifest's first group, so its hash is checked like the others. */
    private void addToManifest(String path) throws IOException {
        com.fasterxml.jackson.databind.ObjectMapper json = new com.fasterxml.jackson.databind.ObjectMapper();
        com.fasterxml.jackson.databind.node.ObjectNode manifest =
                (com.fasterxml.jackson.databind.node.ObjectNode) json.readTree(release.resolve(BenchmarkFixture.MANIFEST).toFile());
        ((com.fasterxml.jackson.databind.node.ArrayNode) manifest.withArray("artifact_groups").get(0).withArray("artifacts"))
                .addObject().put("path", path).put("sha256", "").put("bytes", 0);
        BenchmarkFixture.writeManifest(release, manifest);
        BenchmarkFixture.rehash(release);
    }

    private void replaceInManifest(String from, String to) throws IOException {
        Path manifest = release.resolve(BenchmarkFixture.MANIFEST);
        Files.writeString(manifest, Files.readString(manifest).replace(from, to));
        BenchmarkFixture.rehash(release);
    }

    private void assertRefused(String detail) {
        assertThatThrownBy(() -> ReleaseReader.read(release, MARKDOWN))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(400))
                .hasMessage("The benchmark release cannot be imported: " + detail + ".");
    }

    private void append(String path, String text) throws IOException {
        Path file = release.resolve(path);
        Files.writeString(file, Files.readString(file, StandardCharsets.UTF_8) + text, StandardCharsets.UTF_8);
    }

    private void replaceInDocument(String from, String to) throws IOException {
        Path document = release.resolve(DOCUMENT);
        String text = Files.readString(document, StandardCharsets.UTF_8);
        assertThat(text).contains(from);
        Files.writeString(document, text.replace(from, to), StandardCharsets.UTF_8);
        BenchmarkFixture.rehash(release);
    }

    private void replaceInCases(String from, String to) throws IOException {
        Path cases = release.resolve(ReleaseReader.CASES);
        String text = Files.readString(cases, StandardCharsets.UTF_8);
        assertThat(text).contains(from);
        Files.writeString(cases, text.replaceFirst(java.util.regex.Pattern.quote(from), to), StandardCharsets.UTF_8);
        BenchmarkFixture.rehash(release);
    }
}
