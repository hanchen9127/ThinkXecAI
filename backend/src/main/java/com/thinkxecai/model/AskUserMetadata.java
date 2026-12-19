package com.thinkxecai.model;

import java.util.List;

/**
 * The {@code askUser} part of an assistant message's metadata (ADR 096 §7): the question an Agentic run asked the user
 * and the facts it said were missing. The message's content is the question too.
 */
public record AskUserMetadata(List<String> missingFields, String question) {
}
