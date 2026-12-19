-- Case conditions (ADR 096, change case-conditions): before each Agentic run an extraction call reads the user message
-- the run answers; what it gives is merged by rule and kept here as a change log. One extraction per message read,
-- with one row per value it set or cleared. The current conditions are rebuilt by replaying a session's rows in order.
CREATE TABLE condition_extraction (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    session_id  UUID NOT NULL REFERENCES chat_session(id) ON DELETE CASCADE,
    message_id  UUID NOT NULL UNIQUE REFERENCES chat_message(id) ON DELETE CASCADE,  -- the user message read
    status      TEXT NOT NULL CHECK (status IN ('OK', 'FAILED')),                 -- FAILED: the call failed or its reply was not a JSON object; no rows
    created_at  TIMESTAMP NOT NULL DEFAULT clock_timestamp()                       -- clock_timestamp(), as chat_message: extractions of one session stay in order
);

CREATE INDEX condition_extraction_session_idx ON condition_extraction (session_id, created_at);

CREATE TABLE session_condition (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    extraction_id  UUID NOT NULL REFERENCES condition_extraction(id) ON DELETE CASCADE,
    position       INTEGER NOT NULL CHECK (position >= 0),                        -- the order within the extraction
    field          TEXT NOT NULL,
    kind           TEXT NOT NULL CHECK (kind IN ('SCOPE', 'ID', 'VALUE')),        -- kept so the replay needs no agent or pack
    value          TEXT NOT NULL,
    action         TEXT NOT NULL CHECK (action IN ('SET', 'CLEAR')),
    replaces       TEXT,                                                          -- a correction's old value; else null
    UNIQUE (extraction_id, position),
    CHECK (action = 'SET' OR (kind = 'ID' AND replaces IS NULL))
);
