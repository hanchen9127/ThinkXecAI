-- Evaluation datasets and cases, and the imports that fill them from a local benchmark release (ADR 077).
-- A case has one shape whatever its source: an imported benchmark case and a hand-written one hold the same
-- fields. Imported content stays in this database; none of it is committed.

-- A set of cases. A benchmark dataset names the release it came from, so a report can say what it measured;
-- a release id belongs to at most one dataset.
CREATE TABLE eval_dataset (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name             TEXT NOT NULL,
    source           TEXT NOT NULL CHECK (source IN ('BENCHMARK', 'MANUAL')),
    release_id       TEXT UNIQUE,                                                   -- the manifest's release id; BENCHMARK only
    manifest_sha256  TEXT,                                                          -- the release manifest's SHA-256; BENCHMARK only
    created_at       TIMESTAMP NOT NULL DEFAULT now(),
    CHECK (source = 'MANUAL' OR (release_id IS NOT NULL AND manifest_sha256 IS NOT NULL))
);

-- The knowledge base each corpus of a benchmark dataset was uploaded to, and the name the benchmark gives that
-- corpus's search tool (for trajectory metrics). A knowledge base deleted by hand takes its row with it, and the
-- next import creates the corpus's knowledge base again.
CREATE TABLE eval_dataset_kb (
    dataset_id  UUID NOT NULL REFERENCES eval_dataset(id) ON DELETE CASCADE,
    corpus      TEXT NOT NULL,                                                      -- the corpus folder's name
    kb_id       UUID NOT NULL UNIQUE REFERENCES knowledge_base(id) ON DELETE CASCADE,
    tool_name   TEXT NOT NULL,
    PRIMARY KEY (dataset_id, corpus)
);

-- One question with what a right retrieval and a right answer look like.
CREATE TABLE eval_case (
    id                   UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    dataset_id           UUID NOT NULL REFERENCES eval_dataset(id) ON DELETE CASCADE,
    external_id          TEXT NOT NULL,                                             -- the benchmark's question id, or a hand-written case's own
    question             TEXT NOT NULL,
    question_type        TEXT NOT NULL CHECK (question_type IN ('SIMPLE_RETRIEVAL', 'MULTI_DOCUMENT', 'MULTI_HOP',
                                                                'TEMPORAL_VERSIONED', 'TOOL_USE_DIAGNOSTIC', 'MULTI_SOURCE')),
    difficulty           INTEGER NOT NULL CHECK (difficulty BETWEEN 1 AND 5),
    split                TEXT NOT NULL CHECK (split IN ('DEV', 'TEST')),
    as_of                TIMESTAMPTZ,                                               -- the instant the case is set at (the run clock in an evaluation)
    api_version_context  TEXT,
    reference_answer     TEXT,
    required_assertions  JSONB NOT NULL DEFAULT '[]'::jsonb,                        -- array of {assertionId, text}
    negative_assertions  JSONB NOT NULL DEFAULT '[]'::jsonb,                        -- array of text
    expected_evidence    JSONB NOT NULL DEFAULT '{"documents": [], "records": []}'::jsonb,  -- document evidence with its aligned chunk or reason, and record ids
    required_tools       JSONB NOT NULL DEFAULT '[]'::jsonb,
    expected_hops        JSONB NOT NULL DEFAULT '[]'::jsonb,
    forbidden_shortcuts  JSONB NOT NULL DEFAULT '[]'::jsonb,
    conversation         JSONB,                                                     -- the multi-turn script; null for a single-turn case
    alignment_status     TEXT NOT NULL CHECK (alignment_status IN ('ALIGNED', 'PARTIAL')),
    status               TEXT NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE')),
    source               TEXT NOT NULL CHECK (source IN ('BENCHMARK', 'MANUAL')),
    source_record        JSONB,                                                     -- the whole benchmark record as read; null for a hand-written case
    created_at           TIMESTAMP NOT NULL DEFAULT now(),
    UNIQUE (dataset_id, external_id)
);

-- One import of a release: its status, why it failed, and its report once completed.
CREATE TABLE benchmark_import (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    release_id   TEXT NOT NULL,
    dataset_id   UUID REFERENCES eval_dataset(id) ON DELETE SET NULL,               -- null until the dataset exists
    status       TEXT NOT NULL CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED')),
    reason       TEXT,                                                              -- FAILED only
    report       JSONB,                                                             -- COMPLETED only
    started_at   TIMESTAMP NOT NULL DEFAULT now(),
    finished_at  TIMESTAMP,
    CHECK ((status = 'RUNNING') = (finished_at IS NULL))
);

-- At most one import is recorded as running: a second insert while one runs fails.
CREATE UNIQUE INDEX benchmark_import_one_running ON benchmark_import (status) WHERE status = 'RUNNING';
