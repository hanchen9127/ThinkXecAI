package com.thinkxecai.service;

import com.thinkxecai.model.ParsedMarkdown;

/**
 * Splits Markdown into sections: every top-level heading of any level starts one, and its content
 * runs until the next top-level heading. Headings with no text are skipped together with their
 * content, and text before the first heading belongs to no section. A leading front-matter block is
 * read as the document's metadata and is never a section (ADR 075).
 */
public interface MarkdownParserService {

    /**
     * The front matter (null without one or with an empty block) and the sections in document order (empty when
     * the document has no heading with text).
     *
     * @throws com.thinkxecai.exception.UnreadableMarkdownException when the document is nested too deeply to read,
     *         or its front matter cannot be accepted ({@link com.thinkxecai.exception.FrontMatterException})
     */
    ParsedMarkdown parse(String markdown);

}
