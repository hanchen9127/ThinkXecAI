package com.thinkxecai.service.impl;

import com.thinkxecai.exception.BizException;
import com.thinkxecai.model.entity.ChatSessionEntity;

/** The sessions of evaluation runs are read-only through the API: what a case was scored on never changes (ADR 097). */
final class EvaluationSessions {

    private EvaluationSessions() {
    }

    /** Refuses a write to a session that belongs to an evaluation run. */
    static void requireChat(ChatSessionEntity session) {
        if (session.getEvalRunId() != null) {
            throw new BizException(409, "This session belongs to an evaluation run and cannot be changed.");
        }
    }

}
