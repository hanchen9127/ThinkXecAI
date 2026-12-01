package com.thinkxecai.rag.retrieval;

import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Every {@link RetrievalStrategy} bean under the name it gives, built at startup like the chat model
 * registry: a blank or duplicate name stops startup, naming it. A new strategy is one new bean (ADR 070).
 */
@Component
public class RetrievalStrategyRegistry {

    private final Map<String, RetrievalStrategy> strategies;

    public RetrievalStrategyRegistry(List<RetrievalStrategy> strategies) {
        List<String> blank = strategies.stream()
                .filter(strategy -> strategy.name() == null || strategy.name().isBlank())
                .map(strategy -> strategy.getClass().getName())
                .toList();
        if (!blank.isEmpty()) {
            throw new IllegalStateException("Retrieval strategies without a name: " + String.join(", ", blank));
        }
        List<String> duplicates = strategies.stream()
                .collect(Collectors.groupingBy(RetrievalStrategy::name, TreeMap::new, Collectors.counting()))
                .entrySet().stream()
                .filter(entry -> entry.getValue() > 1)
                .map(Map.Entry::getKey)
                .toList();
        if (!duplicates.isEmpty()) {
            throw new IllegalStateException("Duplicate retrieval strategy names: " + String.join(", ", duplicates));
        }
        this.strategies = strategies.stream()
                .collect(Collectors.toMap(RetrievalStrategy::name, strategy -> strategy, (a, b) -> a, TreeMap::new));
    }

    /** @throws IllegalArgumentException naming the registered strategies when {@code name} is not one */
    public RetrievalStrategy get(String name) {
        RetrievalStrategy strategy = strategies.get(name);
        if (strategy == null) {
            throw new IllegalArgumentException("Unknown retrieval strategy: " + name
                    + " (registered: " + String.join(", ", strategies.keySet()) + ")");
        }
        return strategy;
    }

    /** Sorted. */
    public Collection<String> names() {
        return strategies.keySet();
    }

}
