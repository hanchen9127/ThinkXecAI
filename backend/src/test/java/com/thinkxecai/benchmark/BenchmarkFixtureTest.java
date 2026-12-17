package com.thinkxecai.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class BenchmarkFixtureTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    /** The CI guard's patterns (.github/workflows/benchmark-guard.yml), built here so this file never matches them. */
    private static final Pattern GUARD = Pattern.compile(
            "KB" + "-(BR|API|TS|REL|CASE)-[0-9]{3}|" + "FP" + "-BM-");

    @Test
    void theCommittedManifestListsTheCurrentHashOfEveryFile() throws IOException {
        assertThat(mismatches(BenchmarkFixture.SOURCE))
                .as("fixture files changed without regenerating the manifest: run this class with "
                        + "-Dbenchmark.fixture.regenerate=true")
                .isEmpty();
    }

    @Test
    void everyKnowledgeDocumentAndTheFilesTheImportReadsAreListed() throws IOException {
        List<String> listed = listedPaths(BenchmarkFixture.SOURCE);
        List<String> expected = new ArrayList<>(List.of(
                "data/index/knowledge_chunks.jsonl", "benchmark/resolved/resolved_blueprints.jsonl"));
        expected.addAll(RecordTables.RUNTIME_FILES);
        try (Stream<Path> documents = Files.walk(BenchmarkFixture.SOURCE.resolve("data/knowledge"))) {
            documents.filter(Files::isRegularFile)
                    .forEach(file -> expected.add(BenchmarkFixture.SOURCE.relativize(file).toString().replace('\\', '/')));
        }
        assertThat(listed).containsExactlyInAnyOrderElementsOf(expected);
    }

    @Test
    void aChangedFileIsFoundAndRehashingMakesTheReleaseIntactAgain(@TempDir Path temp) throws IOException {
        Path copy = BenchmarkFixture.copyTo(temp);
        assertThat(mismatches(copy)).isEmpty();
        Path document = copy.resolve(listedPaths(copy).get(0));
        Files.writeString(document, Files.readString(document) + "\nOne more line.\n", StandardCharsets.UTF_8);

        assertThat(mismatches(copy)).containsExactly(listedPaths(copy).get(0));

        BenchmarkFixture.rehash(copy);
        assertThat(mismatches(copy)).isEmpty();
    }

    @Test
    void noFixtureFileMatchesTheCiGuardsIdPatterns() throws IOException {
        try (Stream<Path> files = Files.walk(BenchmarkFixture.SOURCE)) {
            List<Path> matching = files.filter(Files::isRegularFile)
                    .filter(file -> GUARD.matcher(readUtf8(file)).find())
                    .toList();
            assertThat(matching).isEmpty();
        }
    }

    @Test
    void theFixtureHasLfLineEndingsOnly() throws IOException {
        try (Stream<Path> files = Files.walk(BenchmarkFixture.SOURCE)) {
            assertThat(files.filter(Files::isRegularFile).filter(file -> readUtf8(file).contains("\r")).toList())
                    .as("the fixture is -text in .gitattributes; a CR changes its hashes on another checkout")
                    .isEmpty();
        }
    }

    /** Regenerates the committed manifest after the fixture was edited; runs only when asked for. */
    @Test
    @EnabledIfSystemProperty(named = "benchmark.fixture.regenerate", matches = "true")
    void regenerateTheCommittedManifest() {
        BenchmarkFixture.rehash(BenchmarkFixture.SOURCE);
    }

    /** The listed paths whose file is missing or differs from its listed hash, plus the manifest if its checksum differs. */
    static List<String> mismatches(Path root) throws IOException {
        List<String> wrong = new ArrayList<>();
        String checksum = Files.readString(root.resolve(BenchmarkFixture.CHECKSUM)).split("\\s+")[0];
        if (!checksum.equals(BenchmarkFixture.sha256(root.resolve(BenchmarkFixture.MANIFEST)))) {
            wrong.add(BenchmarkFixture.MANIFEST);
        }
        for (JsonNode artifact : artifacts(root)) {
            Path file = root.resolve(artifact.get("path").asText());
            if (!Files.isRegularFile(file) || !artifact.get("sha256").asText().equals(BenchmarkFixture.sha256(file))) {
                wrong.add(artifact.get("path").asText());
            }
        }
        return wrong;
    }

    private static List<String> listedPaths(Path root) throws IOException {
        return artifacts(root).stream().map(artifact -> artifact.get("path").asText()).toList();
    }

    private static List<JsonNode> artifacts(Path root) throws IOException {
        List<JsonNode> all = new ArrayList<>();
        JSON.readTree(root.resolve(BenchmarkFixture.MANIFEST).toFile()).get("artifact_groups")
                .forEach(group -> group.get("artifacts").forEach(all::add));
        return all;
    }

    private static String readUtf8(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
