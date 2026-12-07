package com.thinkxecai.exception;

/**
 * A file's front matter cannot be accepted (ADR 075): it does not parse, is not key: value pairs, is not closed,
 * or gives a known key a value of the wrong type. The message says which, for the uploader.
 */
public class FrontMatterException extends UnreadableMarkdownException {

    public FrontMatterException(String message) {
        super(message);
    }

}
