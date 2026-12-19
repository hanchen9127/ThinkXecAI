package com.thinkxecai.service;

import com.thinkxecai.conditions.CaseConditions;
import com.thinkxecai.conditions.ConditionEntry;
import com.thinkxecai.conditions.ConditionFields;
import com.thinkxecai.conditions.ConditionReading;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** A session's case conditions, kept as a change log (ADR 096 §3, §4). */
public interface CaseConditionService {

    /**
     * Stores the extraction of {@code messageId} and merges what it gave into the session's conditions; an empty
     * {@code extracted} is a failed extraction, stored with no rows. A message already read keeps its stored
     * extraction, which is returned as it was, and a message that no longer exists stores nothing and returns the
     * conditions so far.
     *
     * @throws com.thinkxecai.exception.ChatSessionGoneException when the session no longer exists
     */
    ConditionReading record(UUID sessionId, UUID messageId, ConditionFields fields,
                            Optional<ConditionFields.Extracted> extracted);

    /** The session's conditions now, by replaying its change log. */
    CaseConditions current(UUID sessionId);

    /** The session's extractions in order, each with the conditions after it. */
    List<ConditionEntry> listBySession(UUID sessionId);

}
