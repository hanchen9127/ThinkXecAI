package com.thinkxecai.evaluation.scoring;

import java.util.HashSet;
import java.util.Set;

/**
 * Whether an answer supports a required statement by its words alone (ADR 099): with whitespace removed, the statement
 * is in the answer, or at least half of its distinct character pairs are. It finds wrong statements in right answers
 * too often to score forbidden ones, so it scores required statements only.
 */
public final class WordOverlap {

    private WordOverlap() {
    }

    /** Whether the answer supports the statement; a statement with no text is never supported. */
    public static boolean supports(String answer, String statement) {
        String text = squeezed(statement);
        if (text.isEmpty()) {
            return false;
        }
        String in = squeezed(answer);
        if (in.contains(text)) {
            return true;
        }
        Set<String> pairs = pairs(text);
        if (pairs.isEmpty()) {
            return false;
        }
        long found = pairs.stream().filter(in::contains).count();
        return found * 2 >= pairs.size();
    }

    /** The distinct pairs of adjacent characters, counted by code point. */
    static Set<String> pairs(String text) {
        int[] points = text.codePoints().toArray();
        Set<String> pairs = new HashSet<>();
        for (int i = 0; i + 1 < points.length; i++) {
            pairs.add(new String(points, i, 2));
        }
        return pairs;
    }

    /** The text without whitespace, including no-break spaces. */
    static String squeezed(String text) {
        StringBuilder kept = new StringBuilder();
        (text == null ? "" : text).codePoints()
                .filter(point -> !Character.isWhitespace(point) && !Character.isSpaceChar(point))
                .forEach(kept::appendCodePoint);
        return kept.toString();
    }

}
