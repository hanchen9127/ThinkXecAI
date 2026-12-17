package com.thinkxecai.benchmark;

import com.fasterxml.jackson.core.util.DefaultIndenter;
import com.fasterxml.jackson.core.util.DefaultPrettyPrinter;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HexFormat;
import java.util.stream.Stream;

/**
 * The project's benchmark fixture: a small release in the benchmark's file layout, written for these tests, with ids
 * of its own format. Its bytes are exact ({@code -text} in {@code .gitattributes}), because its manifest lists their
 * SHA-256. Tests copy it, change the copy, and {@link #rehash} it, so each scenario gets an intact release of its own.
 * A copy also gets the SQLite file with the records, built from a script, so that no binary file is committed.
 */
public final class BenchmarkFixture {

    /** The committed fixture, relative to the backend module (Maven's and the IDE's working directory). */
    public static final Path SOURCE = Path.of("src", "test", "resources", "benchmark-fixture");

    public static final String RELEASE_ID = "fixture-bench-v1";
    public static final String MANIFEST = "data/releases/" + RELEASE_ID + "/release_manifest.json";
    public static final String CHECKSUM = "data/releases/" + RELEASE_ID + "/release_manifest.sha256";

    /** The copy's SQLite file. An import finds it by its ending, not by this name. */
    public static final String RECORDS = "data/generated/canonical/fixture.sqlite";
    private static final Path RECORDS_SCRIPT = Path.of("src", "test", "resources", "benchmark-fixture-records.sql");

    private static final ObjectMapper JSON = new ObjectMapper();

    private BenchmarkFixture() {
    }

    /** Copies the committed fixture into {@code target} (an empty or missing directory) and returns it. */
    public static Path copyTo(Path target) {
        try (Stream<Path> files = Files.walk(SOURCE)) {
            for (Path file : (Iterable<Path>) files::iterator) {
                Path to = target.resolve(SOURCE.relativize(file).toString());
                if (Files.isDirectory(file)) {
                    Files.createDirectories(to);
                } else {
                    Files.copy(file, to, StandardCopyOption.REPLACE_EXISTING);
                }
            }
            Files.deleteIfExists(target.resolve(RECORDS));
            changeRecords(target, Files.readString(RECORDS_SCRIPT, StandardCharsets.UTF_8));
            ObjectNode manifest = (ObjectNode) JSON.readTree(target.resolve(MANIFEST).toFile());
            manifest.withArray("artifact_groups").forEach(group -> {
                if (group.get("group_id").asText().equals("records")) {
                    ((ObjectNode) group).withArray("artifacts").addObject().put("path", RECORDS);
                }
            });
            writeManifest(target, manifest);
            rehash(target);
            return target;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Runs {@code sql} on the copy's SQLite file; the caller rehashes the release. */
    public static void changeRecords(Path root, String sql) {
        try (Connection sqlite = DriverManager.getConnection("jdbc:sqlite:" + root.resolve(RECORDS));
             Statement statement = sqlite.createStatement()) {
            statement.executeUpdate(sql);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Makes {@code root}'s release intact again after its files changed: every artifact the manifest lists gets its
     * current SHA-256 and size, each group its totals, and the checksum file the manifest's new SHA-256. A file the
     * manifest does not list stays unlisted.
     */
    public static void rehash(Path root) {
        try {
            ObjectNode manifest = (ObjectNode) JSON.readTree(root.resolve(MANIFEST).toFile());
            for (JsonNode group : manifest.withArray("artifact_groups")) {
                long total = 0;
                for (JsonNode node : group.withArray("artifacts")) {
                    ObjectNode artifact = (ObjectNode) node;
                    byte[] bytes = Files.readAllBytes(root.resolve(artifact.get("path").asText()));
                    artifact.put("sha256", sha256(bytes));
                    artifact.put("bytes", bytes.length);
                    total += bytes.length;
                }
                ((ObjectNode) group).put("file_count", group.withArray("artifacts").size());
                ((ObjectNode) group).put("total_bytes", total);
            }
            writeManifest(root, manifest);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Gives {@code root}'s release another id: its folder under {@code data/releases/} and the manifest's
     * {@code release_id}, with the checksum file to match.
     */
    public static void renameRelease(Path root, String releaseId) {
        try {
            Path from = root.resolve(MANIFEST).getParent();
            Path to = from.resolveSibling(releaseId);
            Files.move(from, to);
            ObjectNode manifest = (ObjectNode) JSON.readTree(to.resolve("release_manifest.json").toFile());
            manifest.put("release_id", releaseId);
            writeManifestIn(to, manifest);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Writes {@code manifest} with LF line endings, and the checksum file that matches it. */
    public static void writeManifest(Path root, JsonNode manifest) throws IOException {
        writeManifestIn(root.resolve(MANIFEST).getParent(), manifest);
    }

    private static void writeManifestIn(Path releaseFolder, JsonNode manifest) throws IOException {
        DefaultIndenter lf = new DefaultIndenter("  ", "\n");
        DefaultPrettyPrinter printer = new DefaultPrettyPrinter().withObjectIndenter(lf).withArrayIndenter(lf);
        byte[] bytes = (JSON.writer(printer).writeValueAsString(manifest) + "\n").getBytes(StandardCharsets.UTF_8);
        Files.write(releaseFolder.resolve("release_manifest.json"), bytes);
        Files.writeString(releaseFolder.resolve("release_manifest.sha256"), sha256(bytes) + "  release_manifest.json\n",
                StandardCharsets.UTF_8);
    }

    public static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static String sha256(Path file) {
        try {
            return sha256(Files.readAllBytes(file));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
