package com.thinkxecai.model;

import java.util.List;

/**
 * One section of a Markdown document: the heading as plain text (embedded for search), the Markdown source
 * between this heading and the next one ("" when there is none), and its place in the document (ADR 075):
 * its number from 1 in document order, and the titles from the outermost enclosing heading down to its own.
 */
public record MarkdownSection(String title, String content, int sectionNo, List<String> headingPath) {

    public MarkdownSection {
        headingPath = List.copyOf(headingPath);
    }

}
