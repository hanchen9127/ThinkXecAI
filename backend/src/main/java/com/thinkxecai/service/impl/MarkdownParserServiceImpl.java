package com.thinkxecai.service.impl;

import com.thinkxecai.model.MarkdownSection;
import com.thinkxecai.service.MarkdownParserService;
import com.vladsch.flexmark.ast.Heading;
import com.vladsch.flexmark.parser.Parser;
import com.vladsch.flexmark.util.ast.Node;
import com.vladsch.flexmark.util.ast.TextCollectingVisitor;
import com.vladsch.flexmark.util.data.MutableDataSet;
import org.springframework.stereotype.Service;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Section content is cut from the source text by node offsets, so tables, code blocks, links and
 * lists reach the model exactly as written (ADR 023). Each section is numbered and gets its heading path
 * from the headings kept so far (ADR 075). Stateless: the flexmark parser is immutable and each call works
 * only on its own text.
 */
@Service
public class MarkdownParserServiceImpl implements MarkdownParserService {

    private static final char BYTE_ORDER_MARK = '﻿';
    /** Whole lines that are empty or hold only spaces and tabs, at the start of the content. */
    private static final Pattern LEADING_BLANK_LINES = Pattern.compile("\\A(?:[ \\t]*\\n)+");

    private final Parser parser = Parser.builder(new MutableDataSet()).build();

    @Override
    public List<MarkdownSection> parse(String markdown) {
        String text = normalize(markdown);
        List<Heading> headings = new ArrayList<>();
        for (Node node = parser.parse(text).getFirstChild(); node != null; node = node.getNext()) {
            if (node instanceof Heading heading) {
                headings.add(heading);
            }
        }

        List<MarkdownSection> sections = new ArrayList<>();
        // The kept headings that enclose the next one, outermost at the bottom.
        Deque<Enclosing> enclosing = new ArrayDeque<>();
        for (int i = 0; i < headings.size(); i++) {
            Heading heading = headings.get(i);
            String title = titleOf(heading);
            if (title.isEmpty()) {
                continue;
            }
            int contentEnd = i + 1 < headings.size() ? headings.get(i + 1).getStartOffset() : text.length();
            // Not strip(): the first line's indentation is part of the Markdown (an indented code block, ADR 035).
            String content = LEADING_BLANK_LINES.matcher(text.substring(heading.getEndOffset(), contentEnd))
                    .replaceFirst("").stripTrailing();

            // A heading's parent is the nearest earlier kept heading of a lower level, so a skipped level leaves no gap.
            while (!enclosing.isEmpty() && enclosing.peek().level() >= heading.getLevel()) {
                enclosing.pop();
            }
            enclosing.push(new Enclosing(heading.getLevel(), title));
            List<String> headingPath = enclosing.reversed().stream().map(Enclosing::title).toList();
            sections.add(new MarkdownSection(title, content, sections.size() + 1, headingPath));
        }
        return sections;
    }

    /** The heading's plain text on one line: inline markup removed, each line break (a setext title) a space. */
    private static String titleOf(Heading heading) {
        return new TextCollectingVisitor().collectAndGetText(heading).replace('\n', ' ').strip();
    }

    private record Enclosing(int level, String title) {
    }

    /** One line-ending style in stored content, and no byte order mark hiding a heading on the first line. */
    private static String normalize(String markdown) {
        String text = markdown.replace("\r\n", "\n").replace('\r', '\n');
        return !text.isEmpty() && text.charAt(0) == BYTE_ORDER_MARK ? text.substring(1) : text;
    }

}
