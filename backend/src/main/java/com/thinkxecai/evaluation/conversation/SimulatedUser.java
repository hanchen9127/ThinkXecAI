package com.thinkxecai.evaluation.conversation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The benchmark's user in a case that holds facts back (ADR 100 §4): it gives a fact only when the agent's question
 * names its category by a keyword, each fact once, so every run of the case meets the same user. It holds no I/O:
 * the case's script and the keywords are given.
 */
public final class SimulatedUser {

    private static final ObjectMapper JSON = new ObjectMapper();

    /** One fact the user can give, as the case's script holds it. */
    private record Fact(String id, String category, String value) {
    }

    private final List<Fact> facts;
    private final int turnLimit;
    private final UserKeywords keywords;
    private final Set<String> given = new HashSet<>();
    private int turns;

    private SimulatedUser(List<Fact> facts, int turnLimit, UserKeywords keywords) {
        this.facts = facts;
        this.turnLimit = turnLimit;
        this.keywords = keywords;
    }

    /**
     * The user of a case, from its script: {@code available_user_facts}, each with {@code fact_id}, {@code category}
     * and {@code user_value}, and {@code max_clarification_turns}.
     *
     * @throws IllegalArgumentException when the script cannot be read
     */
    public static SimulatedUser of(String conversation, UserKeywords keywords) {
        JsonNode script;
        try {
            script = JSON.readTree(conversation);
        } catch (IOException e) {
            throw new IllegalArgumentException("the case's conversation is not JSON", e);
        }
        List<Fact> facts = new ArrayList<>();
        for (JsonNode fact : script.path("available_user_facts")) {
            facts.add(new Fact(fact.path("fact_id").asText(), fact.path("category").asText(),
                    fact.path("user_value").asText()));
        }
        return new SimulatedUser(List.copyOf(facts), Math.max(0, script.path("max_clarification_turns").asInt()),
                keywords);
    }

    /** How many replies the case allows. */
    public int turnLimit() {
        return turnLimit;
    }

    /** How many replies it gave. */
    public int turns() {
        return turns;
    }

    /** Whether it may still reply. */
    public boolean hasTurnsLeft() {
        return turns < turnLimit;
    }

    /**
     * Answers {@code question}: every fact not given yet whose category has a keyword in it, compared in lower case,
     * joined by spaces in the case's order; else the fallback reply. Either counts as one turn.
     */
    public String answer(String question) {
        turns++;
        String lower = question.toLowerCase(Locale.ROOT);
        Set<String> asked = keywords.categories().entrySet().stream()
                .filter(category -> category.getValue().stream().anyMatch(lower::contains))
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());
        List<Fact> giving = facts.stream()
                .filter(fact -> asked.contains(fact.category()) && !given.contains(fact.id()))
                .toList();
        if (giving.isEmpty()) {
            return keywords.fallback();
        }
        giving.forEach(fact -> given.add(fact.id()));
        return giving.stream().map(Fact::value).collect(Collectors.joining(" "));
    }

}
