package com.thinkxecai.model;

import java.util.List;

/**
 * A parsed Markdown file: its front matter, null without one or with an empty block (ADR 075), and its sections
 * in document order.
 */
public record ParsedMarkdown(FrontMatter frontMatter, List<MarkdownSection> sections) {

    public ParsedMarkdown {
        sections = List.copyOf(sections);
    }

}
