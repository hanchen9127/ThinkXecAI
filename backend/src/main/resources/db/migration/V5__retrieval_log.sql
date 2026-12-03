-- One row per retrieval a run made (ADR 074): what was asked, how, and every section returned, as the model
-- saw it. Rows are written only by the agent runtime and never changed; they go with their session and with
-- the user message they were made for. The DATA_TOOL kind and its columns (tool_message_id, tool_name,
-- record_ids) are for the planned data tools; a RETRIEVAL row leaves them null.
CREATE TABLE retrieval_log (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    session_id          UUID NOT NULL REFERENCES chat_session(id) ON DELETE CASCADE,
    trigger_message_id  UUID NOT NULL REFERENCES chat_message(id) ON DELETE CASCADE,  -- the user message the retrieval was made for
    tool_message_id     UUID REFERENCES chat_message(id) ON DELETE CASCADE,           -- DATA_TOOL only: the tool message that made the call
    kind                TEXT NOT NULL CHECK (kind IN ('RETRIEVAL', 'DATA_TOOL')),     -- a fixed list, unlike the registered RAG modes
    mode                TEXT NOT NULL,                                                -- the agent's RAG mode, e.g. 'NAIVE'
    strategy            TEXT,                                                         -- the retrieval strategy, e.g. 'naive'
    tool_name           TEXT,                                                         -- DATA_TOOL only
    query               TEXT NOT NULL,
    filters             JSONB NOT NULL,                                               -- the metadata filter as JSON
    kb_ids              JSONB NOT NULL,                                               -- array of the knowledge-base ids searched
    chunks              JSONB NOT NULL,                                               -- array of the sections returned, each a full snapshot with its provenance
    record_ids          JSONB,                                                        -- DATA_TOOL only
    duration_ms         INTEGER NOT NULL,
    created_at          TIMESTAMP NOT NULL DEFAULT clock_timestamp()                  -- clock_timestamp(), as chat_message: rows written in one transaction keep their order
);

CREATE INDEX retrieval_log_session_id_created_at_idx ON retrieval_log(session_id, created_at);
CREATE INDEX retrieval_log_trigger_message_id_idx ON retrieval_log(trigger_message_id);
