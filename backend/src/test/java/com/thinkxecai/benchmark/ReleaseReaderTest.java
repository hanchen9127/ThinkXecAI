package com.thinkxecai.benchmark;

import com.thinkxecai.exception.BizException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

class ReleaseReaderTest {

    private static final String DOCUMENT = "data/knowledge/guides/FX-DOC-006_reporting_damage.md";

    @TempDir
    private Path temp;

    private Path release;

    @BeforeEach
    void copyTheFixture() {
        release = BenchmarkFixture.copyTo(temp.resolve("release"));
    }

    @Test
    void anIntactReleaseIsRead() throws IOException {
        Release read = ReleaseReader.read(release);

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

        assertThatThrownBy(() -> ReleaseReader.read(release)).isInstanceOf(BizException.class)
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

    private void assertRefused(String detail) {
        assertThatThrownBy(() -> ReleaseReader.read(release))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(400))
                .hasMessage("The benchmark release cannot be imported: " + detail + ".");
    }

    private void append(String path, String text) throws IOException {
        Path file = release.resolve(path);
        Files.writeString(file, Files.readString(file, StandardCharsets.UTF_8) + text, StandardCharsets.UTF_8);
    }

    private void replaceInCases(String from, String to) throws IOException {
        Path cases = release.resolve(ReleaseReader.CASES);
        String text = Files.readString(cases, StandardCharsets.UTF_8);
        assertThat(text).contains(from);
        Files.writeString(cases, text.replaceFirst(java.util.regex.Pattern.quote(from), to), StandardCharsets.UTF_8);
        BenchmarkFixture.rehash(release);
    }
}
