package com.thinkxecai.conditions;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The case conditions as the system message states them at the start of an Agentic run (ADR 096 §5): one field per
 * line, ids by kind, a correction marked with the value it replaced, and after a scope change the ids it cleared and
 * the instruction to query again. After it, the fields that record tools wait for (ADR 098).
 */
public final class ConditionInstructions {

    static final String HEADER = "Case conditions:";
    static final String NONE = "Case conditions: none given yet.";
    static final String QUERY_AGAIN = "Query again under the new conditions, and do not use the cleared ids.";

    private ConditionInstructions() {
    }

    /** The block and, when record tools wait for fields without a value, a line naming those. */
    public static String block(ConditionReading reading, List<String> waitingFor) {
        return waitingFor.isEmpty() ? block(reading) : block(reading) + "\n" + waiting(waitingFor);
    }

    private static String waiting(List<String> fields) {
        return "More tools to look up records are offered once a new message from the user states: "
                + String.join(", ", fields) + ". Only if the question needs records, ask for them with ask_user, even if"
                + " an earlier message gave them.";
    }

    private static String block(ConditionReading reading) {
        CaseConditions conditions = reading.conditions();
        List<ConditionChange> cleared = reading.cleared();
        if (conditions.isEmpty() && cleared.isEmpty()) {
            return NONE;
        }
        Map<String, String> corrected = new LinkedHashMap<>();
        reading.changes().stream()
                .filter(change -> change.action() == ConditionChange.Action.SET && change.replaces() != null)
                .forEach(change -> corrected.put(change.field(), change.replaces()));
        StringBuilder text = new StringBuilder(conditions.isEmpty() ? NONE : HEADER);
        conditions.values().forEach((field, value) -> {
            text.append("\n- ").append(field).append(": ").append(value);
            if (corrected.containsKey(field)) {
                text.append(" (corrected from ").append(corrected.get(field)).append(")");
            }
        });
        conditions.ids().forEach((kind, ids) -> text.append("\n- ").append(kind).append(": ")
                .append(String.join(", ", ids)));
        if (!cleared.isEmpty()) {
            text.append("\nCleared by this message: ")
                    .append(cleared.stream().map(change -> change.field() + " " + change.value())
                            .collect(Collectors.joining(", ")))
                    .append(".");
        }
        if (reading.scopeChanged()) {
            text.append("\n").append(QUERY_AGAIN);
        }
        return text.toString();
    }

}
