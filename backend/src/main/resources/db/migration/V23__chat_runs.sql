-- A chat run is stored with the user message it answers (ADR 102): its request id makes sending safe, its status
-- survives a restart, and its progress is saved with each step. Evaluation runs keep their own state and have no row.
-- Messages saved before this migration have no run.
CREATE TABLE chat_run (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    session_id  UUID NOT NULL REFERENCES chat_session(id) ON DELETE CASCADE,
    message_id  UUID NOT NULL UNIQUE REFERENCES chat_message(id) ON DELETE CASCADE,
    request_id  UUID NOT NULL,
    status      TEXT NOT NULL DEFAULT 'QUEUED' CHECK (status IN ('QUEUED', 'RUNNING', 'ENDED', 'INTERRUPTED')),
    outcome     TEXT CHECK (outcome IN ('ANSWERED', 'ASKED_USER', 'TERMINATED', 'STOPPED', 'MAX_STEPS',
                                        'MODEL_CALLS', 'FAILED')),
    steps       INTEGER NOT NULL DEFAULT 0 CHECK (steps >= 0),
    model_calls INTEGER NOT NULL DEFAULT 0 CHECK (model_calls >= 0),
    queued_at   TIMESTAMP NOT NULL DEFAULT now(),
    started_at  TIMESTAMP,
    ended_at    TIMESTAMP,
    -- A session's request id names one message.
    UNIQUE (session_id, request_id),
    -- An outcome only once the run has ended.
    CHECK ((status = 'ENDED') = (outcome IS NOT NULL))
);

-- The startup check reads the runs that have not ended.
CREATE INDEX chat_run_unfinished ON chat_run (queued_at) WHERE status IN ('QUEUED', 'RUNNING');
