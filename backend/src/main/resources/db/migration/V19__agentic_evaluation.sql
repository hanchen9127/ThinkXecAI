-- Agentic evaluation runs (ADR 097): each case is asked once of an Agentic agent, in a chat session of its own that
-- belongs to the run. The sections its tools returned are an ordinary eval_result row; the rest is in eval_agent_case.

ALTER TABLE eval_run
    ADD COLUMN kind     TEXT NOT NULL DEFAULT 'RETRIEVAL' CHECK (kind IN ('RETRIEVAL', 'AGENTIC')),
    ADD COLUMN agent_id UUID,                                                       -- AGENTIC only; no foreign key: a run outlives its agent
    ADD COLUMN agent    JSONB,                                                      -- {id, name, model, toolPacks, maxModelCalls, maxToolCalls} at the start
    ADD CHECK ((kind = 'AGENTIC') = (agent_id IS NOT NULL)),
    ADD CHECK ((agent_id IS NULL) = (agent IS NULL));

-- The run a session belongs to; null for a chat. Such a session is hidden from the chat lists and read-only.
ALTER TABLE chat_session ADD COLUMN eval_run_id UUID REFERENCES eval_run(id) ON DELETE CASCADE;

CREATE INDEX chat_session_eval_run_idx ON chat_session (eval_run_id) WHERE eval_run_id IS NOT NULL;

-- How the agent's run of one case went, and what its data tools returned. A FAILED case has no eval_result row.
CREATE TABLE eval_agent_case (
    run_id             UUID NOT NULL REFERENCES eval_run(id) ON DELETE CASCADE,
    case_id            UUID NOT NULL REFERENCES eval_case(id) ON DELETE CASCADE,
    session_id         UUID REFERENCES chat_session(id) ON DELETE SET NULL,
    outcome            TEXT NOT NULL CHECK (outcome IN ('ANSWERED', 'TERMINATED', 'ASKED_USER', 'MAX_STEPS',
                                                        'MODEL_CALLS', 'FAILED')),
    reason             TEXT,                                                        -- FAILED only
    model_calls        INTEGER NOT NULL CHECK (model_calls >= 0),
    tool_calls         INTEGER NOT NULL CHECK (tool_calls >= 0),
    max_prompt_tokens  INTEGER,                                                     -- the largest prompt of one model call; null when no reply gave usage
    total_tokens       INTEGER,                                                     -- over all model calls; null when no reply gave usage
    tool_result_chars  INTEGER NOT NULL CHECK (tool_result_chars >= 0),
    records_returned   JSONB NOT NULL,                                              -- array of record ids, in the order first returned
    records_relevant   JSONB NOT NULL,                                              -- array of the case's expected record ids
    record_metrics     JSONB,                                                       -- {"recall", "precision"}; null when no records are expected
    section_metrics    JSONB,                                                       -- {"recall", "precision"} over every section returned; null when not measured
    PRIMARY KEY (run_id, case_id),
    CHECK ((outcome = 'FAILED') = (reason IS NOT NULL))
);

-- A case's rows, found when the case is deleted; a session's, when the session is.
CREATE INDEX eval_agent_case_case ON eval_agent_case (case_id);
CREATE INDEX eval_agent_case_session ON eval_agent_case (session_id);
