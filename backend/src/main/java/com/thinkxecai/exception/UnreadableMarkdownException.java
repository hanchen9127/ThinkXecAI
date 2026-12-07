package com.thinkxecai.exception;

/**
 * A Markdown file cannot be read: it is nested too deeply for the parser, or its front matter cannot be accepted
 * ({@link FrontMatterException}). The message says why, for the uploader; callers put the file's name before it.
 */
public class UnreadableMarkdownException extends RuntimeException {

    public UnreadableMarkdownException(String message) {
        super(message);
    }

}
