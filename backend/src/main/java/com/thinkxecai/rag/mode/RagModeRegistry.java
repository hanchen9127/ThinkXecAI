package com.thinkxecai.rag.mode;

import com.thinkxecai.rag.retrieval.RetrievalStrategyRegistry;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Every {@link RagMode} bean under the name it gives; the names are the valid modes (ADR 070). A blank or
 * duplicate name, a blank label or description (ADR 071), or a mode that uses a strategy no registered strategy
 * provides, stops startup, naming it.
 */
@Component
public class RagModeRegistry {

    private final Map<String, RagMode> modes;

    public RagModeRegistry(List<RagMode> modes, RetrievalStrategyRegistry strategies) {
        List<String> blank = modes.stream()
                .filter(mode -> mode.name() == null || mode.name().isBlank())
                .map(mode -> mode.getClass().getName())
                .toList();
        if (!blank.isEmpty()) {
            throw new IllegalStateException("RAG modes without a name: " + String.join(", ", blank));
        }
        // People choose a mode by its label and description (ADR 071), so a mode must give both.
        List<String> undescribed = modes.stream()
                .filter(mode -> isBlank(mode.label()) || isBlank(mode.description()))
                .map(RagMode::name)
                .sorted()
                .toList();
        if (!undescribed.isEmpty()) {
            throw new IllegalStateException("RAG modes without a label or description: "
                    + String.join(", ", undescribed));
        }
        List<String> duplicates = modes.stream()
                .collect(Collectors.groupingBy(RagMode::name, TreeMap::new, Collectors.counting()))
                .entrySet().stream()
                .filter(entry -> entry.getValue() > 1)
                .map(Map.Entry::getKey)
                .toList();
        if (!duplicates.isEmpty()) {
            throw new IllegalStateException("Duplicate RAG mode names: " + String.join(", ", duplicates));
        }
        List<String> missing = new ArrayList<>();
        for (RagMode mode : modes) {
            mode.strategies().stream()
                    .filter(strategy -> !strategies.names().contains(strategy))
                    .sorted()
                    .forEach(strategy -> missing.add(mode.name() + " uses " + strategy));
        }
        if (!missing.isEmpty()) {
            throw new IllegalStateException("RAG modes use unregistered retrieval strategies: "
                    + String.join(", ", missing));
        }
        // In the order the beans arrive, which nothing depends on: names() and list() each sort for themselves.
        this.modes = modes.stream()
                .collect(Collectors.toMap(RagMode::name, mode -> mode, (a, b) -> a, LinkedHashMap::new));
    }

    /** @throws IllegalArgumentException naming the registered modes when {@code name} is not one */
    public RagMode get(String name) {
        RagMode mode = modes.get(name);
        if (mode == null) {
            throw new IllegalArgumentException("Unknown RAG mode: " + name
                    + " (registered: " + String.join(", ", names()) + ")");
        }
        return mode;
    }

    /** Sorted by name; the names an agent may store (ADR 071). */
    public Collection<String> names() {
        return Collections.unmodifiableSortedSet(new TreeSet<>(modes.keySet()));
    }

    /** Every mode as people are offered them: by {@link RagMode#order()}, then by name (ADR 071). */
    public List<RagMode> list() {
        return modes.values().stream()
                .sorted(Comparator.comparingInt(RagMode::order).thenComparing(RagMode::name))
                .toList();
    }

    private static boolean isBlank(String text) {
        return text == null || text.isBlank();
    }

}
