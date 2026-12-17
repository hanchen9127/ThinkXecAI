package com.thinkxecai.benchmark;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.exception.BizException;
import com.thinkxecai.exception.UnreadableMarkdownException;
import com.thinkxecai.model.FrontMatter;
import com.thinkxecai.service.MarkdownParserService;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * Reads a benchmark release from its folder and checks it against its own hashes before anything is created
 * (ADR 077): the one release manifest must match its checksum file, and every file the import reads (each corpus
 * document, the chunk index, the case file, the record files) must match the SHA-256 the manifest lists for its path,
 * and each document's front matter must carry the {@code doc_id} the chunk index gives it, the id the upload stores it
 * under.
 * No hash is pinned here. Any problem is a {@code 400} naming the file by its path in the release, never an
 * absolute path.
 */
public final class ReleaseReader {

    private static final String RELEASES = "data/releases";
    private static final String MANIFEST = "release_manifest.json";
    private static final String CHECKSUM = "release_manifest.sha256";
    private static final String KNOWLEDGE = "data/knowledge/";
    // Package-private for the tests.
    static final String CHUNK_INDEX = "data/index/knowledge_chunks.jsonl";
    static final String CASES = "benchmark/resolved/resolved_blueprints.jsonl";

    private static final String RECORDS = "data/generated/canonical/";

    /** Characters Windows refuses in a file name; the backslash and colon would also change what the path names. */
    private static final String NOT_IN_A_NAME = "\\:*?\"<>|";
    private static final ObjectMapper JSON = new ObjectMapper();

    private ReleaseReader() {
    }

    /** Reads the release under {@code root}; {@code markdown} reads each document's front matter as the upload does. */
    public static Release read(Path root, MarkdownParserService markdown) {
        Path base = root.toAbsolutePath().normalize();
        String manifestPath = findManifest(base);
        byte[] manifestBytes = bytes(base, manifestPath);
        String manifestSha256 = sha256(manifestBytes);
        String checksumPath = manifestPath.substring(0, manifestPath.length() - MANIFEST.length()) + CHECKSUM;
        if (!Files.isRegularFile(base.resolve(checksumPath))) {
            throw refused(checksumPath + " is missing");
        }
        String expected = new String(bytes(base, checksumPath), StandardCharsets.US_ASCII).trim().split("\\s+")[0];
        if (!expected.equalsIgnoreCase(manifestSha256)) {
            throw refused(manifestPath + " does not match " + checksumPath);
        }

        JsonNode manifest = parse(manifestPath, manifestBytes);
        String releaseId = manifest.path("release_id").asText("");
        if (releaseId.isBlank()) {
            throw refused(manifestPath + " has no release_id");
        }
        Map<String, String> listed = listedHashes(manifestPath, manifest);

        Set<String> documentPaths = new TreeSet<>(documentsOnDisk(base));
        listed.keySet().stream().filter(ReleaseReader::isCorpusDocument).forEach(documentPaths::add);

        Map<String, IndexChunk> chunkIndex = chunkIndex(checked(base, CHUNK_INDEX, listed));
        Map<String, List<Release.Document>> byCorpus = new TreeMap<>();
        // A knowledge base holds one document per doc_id (ADR 075): a second one would never be uploaded.
        Map<String, String> pathByCorpusDocId = new LinkedHashMap<>();
        for (String path : documentPaths) {
            byte[] content = checked(base, path, listed);
            String[] parts = path.split("/");
            String docId = docId(path, chunkIndex);
            checkFrontMatterDocId(path, content, docId, markdown);
            String first = pathByCorpusDocId.putIfAbsent(parts[2] + "/" + docId, path);
            if (first != null) {
                throw refused(first + " and " + path + " have the same doc_id " + docId);
            }
            byCorpus.computeIfAbsent(parts[2], corpus -> new ArrayList<>())
                    .add(new Release.Document(path, docId, parts[3], content));
        }
        List<Release.Corpus> corpora = new ArrayList<>();
        byCorpus.forEach((corpus, documents) ->
                corpora.add(new Release.Corpus(corpus, toolName(corpus, chunkIndex), List.copyOf(documents))));

        return new Release(releaseId, manifestSha256, List.copyOf(corpora), chunkIndex,
                cases(checked(base, CASES, listed)), recordFiles(base, manifestPath, listed));
    }

    /** The one SQLite file, whatever it is called, and the JSON Lines files. Nothing else there is read. */
    private static RecordFiles recordFiles(Path base, String manifestPath, Map<String, String> listed) {
        List<String> sqlite = listed.keySet().stream().filter(ReleaseReader::isRecordDatabase).sorted().toList();
        if (sqlite.size() != 1) {
            throw refused(manifestPath + (sqlite.isEmpty() ? " lists no .sqlite file directly under " + RECORDS
                    : " lists more than one .sqlite file directly under " + RECORDS + ": " + sqlite));
        }
        Map<String, byte[]> runtime = new LinkedHashMap<>();
        for (String path : RecordTables.RUNTIME_FILES) {
            runtime.put(path, checked(base, path, listed));
        }
        return new RecordFiles(checked(base, sqlite.get(0), listed), runtime);
    }

    private static boolean isRecordDatabase(String path) {
        return path.startsWith(RECORDS) && path.endsWith(".sqlite") && isPlainName(path.substring(RECORDS.length()))
                && path.indexOf('/', RECORDS.length()) < 0;
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String findManifest(Path base) {
        Path releases = base.resolve(RELEASES);
        List<String> found = new ArrayList<>();
        if (Files.isDirectory(releases)) {
            try (Stream<Path> folders = Files.list(releases)) {
                folders.filter(folder -> Files.isRegularFile(folder.resolve(MANIFEST)))
                        .forEach(folder -> found.add(RELEASES + "/" + folder.getFileName() + "/" + MANIFEST));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        if (found.size() != 1) {
            throw refused(found.isEmpty() ? "no " + MANIFEST + " under " + RELEASES
                    : "more than one " + MANIFEST + " under " + RELEASES + ": " + found.stream().sorted().toList());
        }
        return found.get(0);
    }

    /** Path to SHA-256 for every artifact the manifest lists. */
    private static Map<String, String> listedHashes(String manifestPath, JsonNode manifest) {
        Map<String, String> listed = new LinkedHashMap<>();
        for (JsonNode group : manifest.path("artifact_groups")) {
            for (JsonNode artifact : group.path("artifacts")) {
                String path = artifact.path("path").asText("");
                String sha256 = artifact.path("sha256").asText("");
                if (!path.isBlank() && !sha256.isBlank()) {
                    listed.put(path, sha256.toLowerCase(Locale.ROOT));
                }
            }
        }
        if (listed.isEmpty()) {
            throw refused(manifestPath + " lists no file hashes");
        }
        return listed;
    }

    /** Markdown files directly inside a folder under data/knowledge/, as release paths. */
    private static List<String> documentsOnDisk(Path base) {
        Path knowledge = base.resolve(KNOWLEDGE);
        if (!Files.isDirectory(knowledge)) {
            throw refused(KNOWLEDGE + " is missing");
        }
        try (Stream<Path> corpora = Files.list(knowledge)) {
            List<String> paths = new ArrayList<>();
            for (Path corpus : corpora.filter(Files::isDirectory).toList()) {
                try (Stream<Path> files = Files.list(corpus)) {
                    files.filter(Files::isRegularFile)
                            .filter(file -> file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".md"))
                            .forEach(file -> paths.add(KNOWLEDGE + corpus.getFileName() + "/" + file.getFileName()));
                }
            }
            return paths;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * {@code data/knowledge/<corpus>/<file>.md}, with no step that could leave the folder or that a file system reads
     * differently: no {@code .} or {@code ..}, no name ending in a dot or a space, no backslash (a separator on
     * Windows), no colon (a drive or stream on Windows), no other character Windows refuses in a name, and no
     * control character. The same rule on every platform, so a release that imports on one imports on all.
     */
    private static boolean isCorpusDocument(String path) {
        String[] parts = path.split("/", -1);
        return path.startsWith(KNOWLEDGE) && parts.length == 4 && isPlainName(parts[2]) && isPlainName(parts[3])
                && path.toLowerCase(Locale.ROOT).endsWith(".md");
    }

    private static boolean isPlainName(String name) {
        // "." and ".." end with a dot; Windows drops a trailing dot or space, and Java refuses a trailing space there.
        return !name.isEmpty() && !name.endsWith(".") && !name.endsWith(" ")
                && name.chars().noneMatch(c -> NOT_IN_A_NAME.indexOf(c) >= 0 || c < 0x20 || c == 0x7f);
    }

    /**
     * The upload stores a document under its front matter's {@code doc_id}, and a later import finds it by the chunk
     * index's: the two must be the same, or a resumed import would upload the document again (ADR 077).
     */
    private static void checkFrontMatterDocId(String path, byte[] content, String docId, MarkdownParserService markdown) {
        FrontMatter frontMatter;
        try {
            frontMatter = markdown.parse(new String(content, StandardCharsets.UTF_8)).frontMatter();
        } catch (UnreadableMarkdownException e) {
            throw refused(path + ": " + e.getMessage());
        }
        String own = frontMatter == null ? null : frontMatter.docId();
        if (own == null) {
            throw refused(path + " has no doc_id in its front matter");
        }
        if (!own.equals(docId)) {
            throw refused(path + " has doc_id " + own + " in its front matter, but " + CHUNK_INDEX + " gives it " + docId);
        }
    }

    /** The file's bytes, after checking it exists, is listed, and matches its listed hash. */
    private static byte[] checked(Path base, String path, Map<String, String> listed) {
        if (!Files.isRegularFile(base.resolve(path))) {
            throw refused(path + " is missing");
        }
        String expected = listed.get(path);
        if (expected == null) {
            throw refused(path + " has no hash in the release manifest");
        }
        byte[] content = bytes(base, path);
        if (!expected.equals(sha256(content))) {
            throw refused(path + " does not match its hash in the release manifest");
        }
        return content;
    }

    private static Map<String, IndexChunk> chunkIndex(byte[] content) {
        Map<String, IndexChunk> index = new LinkedHashMap<>();
        forEachLine(CHUNK_INDEX, content, (line, row) -> {
            String evidenceId = text(row, "evidence_id", CHUNK_INDEX, line);
            String sourcePath = text(row, "source_path", CHUNK_INDEX, line);
            if (!isCorpusDocument(sourcePath)) {
                throw refused(CHUNK_INDEX + " line " + line + ": source_path is not a corpus document");
            }
            index.put(evidenceId, new IndexChunk(evidenceId, text(row, "doc_id", CHUNK_INDEX, line),
                    sourcePath, sourcePath.split("/")[2], text(row, "section", CHUNK_INDEX, line),
                    text(row, "tool", CHUNK_INDEX, line)));
        });
        return index;
    }

    /** The one {@code doc_id} the chunk index gives the document at {@code path}. */
    private static String docId(String path, Map<String, IndexChunk> chunkIndex) {
        Set<String> ids = new TreeSet<>();
        chunkIndex.values().stream().filter(chunk -> chunk.sourcePath().equals(path)).map(IndexChunk::docId)
                .forEach(ids::add);
        if (ids.size() != 1) {
            throw refused(CHUNK_INDEX + (ids.isEmpty() ? " has no chunk of " + path
                    : " gives " + path + " more than one doc_id: " + ids));
        }
        return ids.iterator().next();
    }

    /** The one tool name the chunk index gives a corpus's documents. */
    private static String toolName(String corpus, Map<String, IndexChunk> chunkIndex) {
        Set<String> tools = new TreeSet<>();
        chunkIndex.values().stream().filter(chunk -> chunk.corpus().equals(corpus)).map(IndexChunk::tool)
                .forEach(tools::add);
        if (tools.size() != 1) {
            throw refused(CHUNK_INDEX + " gives corpus " + corpus
                    + (tools.isEmpty() ? " no tool name" : " more than one tool name: " + tools));
        }
        return tools.iterator().next();
    }

    private static List<BenchmarkCase> cases(byte[] content) {
        List<BenchmarkCase> cases = new ArrayList<>();
        Set<String> ids = new TreeSet<>();
        forEachLine(CASES, content, (line, record) -> {
            BenchmarkCase parsed;
            try {
                parsed = BenchmarkCaseParser.parse(record);
            } catch (IllegalArgumentException e) {
                throw refused(CASES + " line " + line + ": " + e.getMessage());
            }
            if (!ids.add(parsed.externalId())) {
                throw refused(CASES + " line " + line + ": question_id is not unique");
            }
            cases.add(parsed);
        });
        return cases;
    }

    private interface LineHandler {
        void accept(int line, JsonNode row);
    }

    /** Each non-blank line of a JSON Lines file, numbered from 1. */
    private static void forEachLine(String path, byte[] content, LineHandler handler) {
        String[] lines = new String(content, StandardCharsets.UTF_8).split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (!lines[i].isBlank()) {
                JsonNode row = parse(path + " line " + (i + 1), lines[i].getBytes(StandardCharsets.UTF_8));
                if (!row.isObject()) {
                    throw refused(path + " line " + (i + 1) + " is not a JSON object");
                }
                handler.accept(i + 1, row);
            }
        }
    }

    private static String text(JsonNode row, String field, String path, int line) {
        JsonNode value = row.get(field);
        if (value == null || !value.isTextual() || value.asText().isBlank()) {
            throw refused(path + " line " + line + ": " + field + " is missing");
        }
        return value.asText();
    }

    private static JsonNode parse(String where, byte[] content) {
        try {
            return JSON.readTree(content);
        } catch (JsonProcessingException e) {
            throw refused(where + " is not valid JSON");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static byte[] bytes(Path base, String path) {
        try {
            return Files.readAllBytes(base.resolve(path));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static BizException refused(String message) {
        return new BizException(400, "The benchmark release cannot be imported: " + message + ".");
    }
}
