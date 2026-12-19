package com.thinkxecai.datatool;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.common.LogText;
import com.thinkxecai.service.ToolFacadeService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Every {@link DataToolPack} bean under its name (ADR 083, 094). Startup stops, naming the cause, when a pack or tool
 * name is not lower case with digits and underscores, a label, group or description is blank, two packs share a
 * name, two tools share a name, a tool takes the name of another tool (stored or called), or a tool declares
 * {@code asOf} itself. It also stops when a condition field (ADR 096) is not lower camel case, has no kind or
 * description, is {@code asOf} or {@code apiVersion}, is declared twice by one pack, or is declared by two packs with a
 * different kind or allowed values. Each tool's callback is built once here: it holds no state of a run.
 */
@Slf4j
@Component
public class DataToolPackRegistry {

    private static final Pattern NAME = Pattern.compile("[a-z][a-z0-9_]*");
    private static final Pattern FIELD_NAME = Pattern.compile("[a-z][a-zA-Z0-9]*");

    private final Map<String, DataToolPack> packs;
    private final Map<String, List<ToolCallback>> callbacks;
    private final Map<String, List<ConditionField>> conditionFields;

    /** Every pack bean; there may be none. */
    @Autowired
    public DataToolPackRegistry(ObjectProvider<DataToolPack> packs, ToolFacadeService tools, ObjectMapper objectMapper) {
        this(packs.orderedStream().toList(), tools, objectMapper);
    }

    public DataToolPackRegistry(List<DataToolPack> packs, ToolFacadeService tools, ObjectMapper objectMapper) {
        List<String> problems = new ArrayList<>();
        for (DataToolPack pack : packs) {
            String packName = pack.name();
            if (packName == null || !NAME.matcher(packName).matches()) {
                problems.add("pack name not lower case: " + packName + " (" + pack.getClass().getName() + ")");
                continue;
            }
            if (isBlank(pack.label()) || isBlank(pack.description())) {
                problems.add(packName + " has no label or description");
            }
            for (DataTool tool : pack.tools()) {
                String toolName = tool.name();
                if (toolName == null || !NAME.matcher(toolName).matches()) {
                    problems.add(packName + " has a tool name not lower case: " + toolName);
                    continue;
                }
                if (isBlank(tool.group()) || isBlank(tool.description())) {
                    problems.add(toolName + " has no group or description");
                }
                if (tool.parameters().stream().anyMatch(p -> DataToolCallback.AS_OF.equals(p.name()))) {
                    problems.add(toolName + " declares " + DataToolCallback.AS_OF + ", which every pack tool gets");
                }
                if (tools.toolNames().contains(toolName)) {
                    problems.add(toolName + " is the name of another tool");
                }
            }
        }
        conditionFieldProblems(packs, problems);
        duplicates(packs.stream().map(DataToolPack::name)).forEach(name -> problems.add("duplicate pack name: " + name));
        duplicates(packs.stream().flatMap(pack -> pack.tools().stream()).map(DataTool::name))
                .forEach(name -> problems.add("duplicate tool name: " + name));
        if (!problems.isEmpty()) {
            throw new IllegalStateException("Data tool packs: " + String.join("; ", problems));
        }
        this.packs = packs.stream().collect(Collectors.toMap(DataToolPack::name, pack -> pack, (a, b) -> a,
                TreeMap::new));
        Map<String, List<ToolCallback>> built = new LinkedHashMap<>();
        for (DataToolPack pack : this.packs.values()) {
            built.put(pack.name(), pack.tools().stream()
                    .<ToolCallback>map(tool -> new DataToolCallback(tool, objectMapper))
                    .toList());
        }
        this.callbacks = Collections.unmodifiableMap(built);
        this.conditionFields = this.packs.values().stream().collect(Collectors.toUnmodifiableMap(DataToolPack::name,
                pack -> List.copyOf(pack.conditionFields())));
    }

    /** Sorted; the names an agent may list in {@code allowedToolPacks}. */
    public Collection<String> names() {
        return Collections.unmodifiableSet(packs.keySet());
    }

    /** Every pack, sorted by name. */
    public List<DataToolPack> list() {
        return List.copyOf(packs.values());
    }

    /**
     * The callbacks of every pack named, in the list's order, each pack once. A name no pack has (only possible if
     * the startup check was bypassed) is skipped with a warning.
     */
    public List<ToolCallback> callbacksFor(List<String> packNames) {
        if (packNames == null || packNames.isEmpty()) {
            return List.of();
        }
        List<ToolCallback> selected = new ArrayList<>();
        List<String> unknown = new ArrayList<>();
        for (String name : new LinkedHashSet<>(packNames.stream().filter(Objects::nonNull).toList())) {
            List<ToolCallback> pack = callbacks.get(name);
            if (pack == null) {
                unknown.add(name);
            } else {
                selected.addAll(pack);
            }
        }
        if (!unknown.isEmpty()) {
            log.warn("Skipping allowedToolPacks entries that are not packs: {}", LogText.safe(unknown));
        }
        return List.copyOf(selected);
    }

    /**
     * The condition fields of every pack named, in the list's order, each field once (packs that share a field agree
     * on it, checked at startup). A name no pack has is skipped, as in {@link #callbacksFor}.
     */
    public List<ConditionField> conditionFieldsFor(List<String> packNames) {
        if (packNames == null || packNames.isEmpty()) {
            return List.of();
        }
        Map<String, ConditionField> fields = new LinkedHashMap<>();
        for (String name : new LinkedHashSet<>(packNames.stream().filter(Objects::nonNull).toList())) {
            for (ConditionField field : conditionFields.getOrDefault(name, List.of())) {
                fields.putIfAbsent(field.name(), field);
            }
        }
        return List.copyOf(fields.values());
    }

    private static void conditionFieldProblems(List<DataToolPack> packs, List<String> problems) {
        Map<String, ConditionField> first = new TreeMap<>();
        Map<String, String> firstPack = new TreeMap<>();
        for (DataToolPack pack : packs) {
            Set<String> own = new TreeSet<>();
            for (ConditionField field : pack.conditionFields()) {
                String name = field.name();
                if (name == null || !FIELD_NAME.matcher(name).matches()) {
                    problems.add(pack.name() + " has a condition field not lower camel case: " + name);
                    continue;
                }
                if (ConditionField.AS_OF.equals(name) || ConditionField.API_VERSION.equals(name)) {
                    problems.add(pack.name() + " declares the condition field " + name + ", which every agent has");
                    continue;
                }
                if (field.kind() == null || isBlank(field.description())) {
                    problems.add(pack.name() + "'s condition field " + name + " has no kind or description");
                    continue;
                }
                if (!own.add(name)) {
                    problems.add(pack.name() + " declares the condition field " + name + " twice");
                    continue;
                }
                ConditionField earlier = first.putIfAbsent(name, field);
                if (earlier == null) {
                    firstPack.put(name, pack.name());
                } else if (earlier.kind() != field.kind() || !earlier.allowedValues().equals(field.allowedValues())) {
                    problems.add("condition field " + name + " differs between packs " + firstPack.get(name)
                            + " and " + pack.name());
                }
            }
        }
    }

    private static Set<String> duplicates(Stream<String> names) {
        return names.filter(Objects::nonNull)
                .collect(Collectors.groupingBy(name -> name, TreeMap::new, Collectors.counting()))
                .entrySet().stream()
                .filter(entry -> entry.getValue() > 1)
                .map(Map.Entry::getKey)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static boolean isBlank(String text) {
        return text == null || text.isBlank();
    }

}
