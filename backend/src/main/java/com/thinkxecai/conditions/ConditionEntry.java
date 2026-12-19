package com.thinkxecai.conditions;

import java.util.List;
import java.util.UUID;

/** One extraction of a session, as listed: the message it read, whether it succeeded, its changes, and the conditions after it. */
public record ConditionEntry(UUID messageId, boolean failed, List<ConditionChange> changes, CaseConditions after) {

    public ConditionEntry {
        changes = List.copyOf(changes);
    }

}
