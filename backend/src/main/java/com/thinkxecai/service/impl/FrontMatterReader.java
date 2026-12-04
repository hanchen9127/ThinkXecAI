package com.thinkxecai.service.impl;

import com.thinkxecai.exception.FrontMatterException;
import com.thinkxecai.model.FrontMatter;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.MarkedYAMLException;
import org.yaml.snakeyaml.error.YAMLException;
import org.yaml.snakeyaml.nodes.Tag;
import org.yaml.snakeyaml.representer.Representer;
import org.yaml.snakeyaml.resolver.Resolver;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Reads the front-matter block flexmark found at the start of a file (ADR 075): checks that it is closed, parses
 * its lines with SnakeYAML's safe loading, and checks the known keys' types. Strict: anything it cannot read as
 * intended is a {@link FrontMatterException}, never a half-read block.
 */
final class FrontMatterReader {

    private static final Set<String> TEXT_KEYS = Set.of("doc_id", "doc_type", "authority", "language");
    private static final Set<String> LIST_KEYS = Set.of("product_areas", "supersedes", "error_codes", "rule_ids");
    private static final Set<String> DATE_KEYS = Set.of("effective_from", "effective_to");
    private static final String API_VERSIONS = "api_versions";
    private static final String ALL_SUPPORTED = "all_supported";
    private static final Pattern DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
    private static final Pattern CLOSING_LINE = Pattern.compile("(?:---|\\.\\.\\.)[ \\t]*");
    /** Aliases may not build large structures out of a small block ("billion laughs"). */
    private static final int MAX_ALIASES = 10;

    private FrontMatterReader() {
    }

    /**
     * @param block the block's source from its opening {@code ---} line to the end of its closing line, or to the
     *              end of the file when nothing closes it
     * @return the front matter, or null for an empty block (no keys)
     */
    static FrontMatter read(String block) {
        List<String> lines = block.stripTrailing().lines().toList();
        if (lines.size() < 2 || !CLOSING_LINE.matcher(lines.getLast()).matches()) {
            throw new FrontMatterException("front matter is not closed: a file whose first line is --- must close "
                    + "it with a line --- or ... (a thematic break cannot be the first line)");
        }
        Object loaded = load(String.join("\n", lines.subList(1, lines.size() - 1)));
        if (loaded == null) {
            return null;
        }
        if (!(loaded instanceof Map<?, ?> map)) {
            throw new FrontMatterException("front matter must be key: value pairs");
        }
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                throw new FrontMatterException("front matter keys must be text, not " + entry.getKey());
            }
            checkType(key, entry.getValue());
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> values = (Map<String, Object>) map;
        return new FrontMatter(values);
    }

    /** A new Yaml per call: SnakeYAML's loader is not thread-safe. */
    private static Object load(String yaml) {
        LoaderOptions options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        options.setMaxAliasesForCollections(MAX_ALIASES);
        DumperOptions dumperOptions = new DumperOptions();
        Yaml loader = new Yaml(new SafeConstructor(options), new Representer(dumperOptions), dumperOptions, options,
                new ResolverWithoutTimestamps());
        try {
            return loader.load(yaml);
        } catch (MarkedYAMLException e) {
            String problem = e.getProblem() == null ? "" : ": " + e.getProblem();
            // The mark counts from 0 within the block's inner lines; the file's line 1 is the opening ---.
            int line = e.getProblemMark() == null ? -1 : e.getProblemMark().getLine() + 2;
            throw new FrontMatterException("front matter is not valid YAML" + (line < 0 ? "" : " (line " + line + ")")
                    + problem);
        } catch (YAMLException e) {
            throw new FrontMatterException("front matter is not valid YAML: " + e.getMessage());
        }
    }

    private static void checkType(String key, Object value) {
        if (TEXT_KEYS.contains(key) && !(value instanceof String)) {
            throw wrongType(key, "text");
        }
        if (LIST_KEYS.contains(key) && !isListOfText(value)) {
            throw wrongType(key, "a list of text, e.g. [A, B]");
        }
        if (key.equals(API_VERSIONS) && !isListOfText(value) && !ALL_SUPPORTED.equals(value)) {
            throw wrongType(key, "a list of text or " + ALL_SUPPORTED);
        }
        if (DATE_KEYS.contains(key) && value != null && !isDate(value)) {
            throw wrongType(key, "a date (yyyy-MM-dd)");
        }
    }

    private static boolean isListOfText(Object value) {
        return value instanceof List<?> list && list.stream().allMatch(String.class::isInstance);
    }

    /** yyyy-MM-dd exactly (2026-1-5 is not), and a real date. Unquoted dates arrive as text: no timestamp resolver. */
    private static boolean isDate(Object value) {
        if (!(value instanceof String text) || !DATE.matcher(text).matches()) {
            return false;
        }
        try {
            LocalDate.parse(text);
            return true;
        } catch (DateTimeParseException e) {
            return false;
        }
    }

    private static FrontMatterException wrongType(String key, String expected) {
        return new FrontMatterException("front matter: " + key + " must be " + expected);
    }

    /**
     * SnakeYAML's own implicit types without the timestamp, so 2026-01-05 stays the text it was written as, quoted
     * or not, in every key (ADR 075).
     */
    private static final class ResolverWithoutTimestamps extends Resolver {

        @Override
        protected void addImplicitResolvers() {
            addImplicitResolver(Tag.BOOL, BOOL, "yYnNtTfFoO");
            addImplicitResolver(Tag.INT, INT, "-+0123456789");
            addImplicitResolver(Tag.FLOAT, FLOAT, "-+0123456789.");
            addImplicitResolver(Tag.MERGE, MERGE, "<");
            addImplicitResolver(Tag.NULL, NULL, "~nN\0");
            addImplicitResolver(Tag.NULL, EMPTY, null);
        }

    }

}
