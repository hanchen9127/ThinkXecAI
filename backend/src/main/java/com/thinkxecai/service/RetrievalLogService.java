package com.thinkxecai.service;

import com.thinkxecai.exception.ChatSessionGoneException;
import com.thinkxecai.model.RetrievalLogEntry;

import java.util.List;
import java.util.UUID;

/** Records and lists the retrieval log (ADR 074). Written only by the agent runtime. */
public interface RetrievalLogService {

    /**
     * Writes one row in its own transaction, with the session locked as a new message locks it (ADR 037),
     * so the session cannot be deleted meanwhile. The entry's {@code id} and {@code createdAt} are ignored.
     *
     * @return the row as stored, with its database-generated id and timestamp
     * @throws ChatSessionGoneException if the session no longer exists; nothing is written
     */
    RetrievalLogEntry record(RetrievalLogEntry entry);

    /** A session's rows, oldest first; empty for a session without rows. */
    List<RetrievalLogEntry> listBySession(UUID sessionId);

}
