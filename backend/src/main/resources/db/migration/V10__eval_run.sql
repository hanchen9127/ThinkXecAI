-- Retrieval-only evaluation runs and their per-case results (ADR 079). A run records what it measured (the release,
-- strategies, k values, filters, embedding identity, and the knowledge bases' chunk counts), and its report is
-- computed from the stored results alone, so it reads the same whatever changes afterwards.

-- One run over a dataset's cases.
CREATE TABLE eval_run (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    dataset_id          UUID NOT NULL REFERENCES eval_dataset(id) ON DELETE CASCADE,
    release_id          TEXT,                                                       -- the dataset's at the start; null for a manual dataset
    manifest_sha256     TEXT,
    strategies          JSONB NOT NULL,                                             -- array of strategy names
    k_values            JSONB NOT NULL,                                             -- array of k values
    filters             JSONB NOT NULL,                                             -- {questionTypes, splits, difficulties}, each null when not given
    embedding_identity  JSONB,                                                      -- the identity the run searched with; null until read
    kb_chunk_counts     JSONB,                                                      -- array of {kbId, kbName, chunks}; null until read
    status              TEXT NOT NULL CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED', 'STOPPED')),
    reason              TEXT,                                                       -- FAILED only
    cases_total         INTEGER NOT NULL CHECK (cases_total > 0),
    cases_done          INTEGER NOT NULL DEFAULT 0 CHECK (cases_done BETWEEN 0 AND cases_total),
    started_at          TIMESTAMP NOT NULL DEFAULT now(),
    finished_at         TIMESTAMP,
    CHECK ((status = 'RUNNING') = (finished_at IS NULL))
);

-- At most one run is recorded as running: a second insert while one runs fails.
CREATE UNIQUE INDEX eval_run_one_running ON eval_run (status) WHERE status = 'RUNNING';

-- What one strategy retrieved for one case, the case's aligned chunks at the time, and the metrics at every k.
-- Chunk ids are kept as values, not foreign keys: a result outlives the chunks it ranked.
CREATE TABLE eval_result (
    run_id     UUID NOT NULL REFERENCES eval_run(id) ON DELETE CASCADE,
    case_id    UUID NOT NULL REFERENCES eval_case(id) ON DELETE CASCADE,
    strategy   TEXT NOT NULL,
    retrieved  JSONB NOT NULL,                                                      -- the ranked chunk ids, best first
    relevant   JSONB NOT NULL,                                                      -- the case's aligned chunk ids
    metrics    JSONB,                                                               -- {"<k>": {"<metric>": value}}; null when not measured
    PRIMARY KEY (run_id, case_id, strategy)
);

-- A case's results, found when the case is deleted.
CREATE INDEX eval_result_case ON eval_result (case_id);
