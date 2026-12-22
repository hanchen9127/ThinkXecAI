-- Scoring a completed Agentic run's stored answers (ADR 099): word overlap and the trajectory by rule, and the verdicts
-- of judges outside the application. A run can be scored several times; the run's own rows never change. Pass, shares
-- and means are read from these rows, never stored, so a verdict given later cannot leave them stale.

CREATE TABLE eval_scoring (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id          UUID NOT NULL REFERENCES eval_run(id) ON DELETE CASCADE,
    support_kbs     JSONB,                                                          -- array of knowledge base ids; null when no support corpus was set
    status          TEXT NOT NULL CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED', 'STOPPED')),
    reason          TEXT,                                                           -- FAILED only
    cases_total     INTEGER NOT NULL CHECK (cases_total >= 0),
    cases_done      INTEGER NOT NULL DEFAULT 0 CHECK (cases_done BETWEEN 0 AND cases_total),
    started_at      TIMESTAMP NOT NULL DEFAULT now(),
    finished_at     TIMESTAMP,
    CHECK ((status = 'RUNNING') = (finished_at IS NULL)),
    CHECK ((status = 'FAILED') = (reason IS NOT NULL))
);

CREATE INDEX eval_scoring_run ON eval_scoring (run_id, started_at);
CREATE UNIQUE INDEX eval_scoring_one_running ON eval_scoring (status) WHERE status = 'RUNNING';

-- One scored case. A case that ended without an answer is never judged, so has no claims and no faithfulness or
-- relevancy. Counts are {"counted", "total"}; steps are {"completed", "total", "concludes"}, the conclusion read with
-- the statements.
CREATE TABLE eval_answer_score (
    scoring_id          UUID NOT NULL REFERENCES eval_scoring(id) ON DELETE CASCADE,
    case_id             UUID NOT NULL REFERENCES eval_case(id) ON DELETE CASCADE,
    answered            BOOLEAN NOT NULL,
    judged_by           TEXT,                                                       -- the judge's name; null until judged
    claims              JSONB,                                                      -- array of {text, relevant, supported}; null until judged
    faithfulness        JSONB,                                                      -- supported of all claims; null until judged, or without claims
    relevancy           JSONB,                                                      -- relevant of all claims; null until judged, or without claims
    tools_used          JSONB NOT NULL,
    steps               JSONB NOT NULL,
    calls_wasted        JSONB NOT NULL,
    only_support_cases  BOOLEAN,                                                    -- null when no support corpus was set
    PRIMARY KEY (scoring_id, case_id),
    CHECK (answered OR judged_by IS NULL),
    CHECK ((judged_by IS NULL) = (claims IS NULL)),
    CHECK (judged_by IS NOT NULL OR (faithfulness IS NULL AND relevancy IS NULL))
);

CREATE INDEX eval_answer_score_case ON eval_answer_score (case_id);

-- One row per required and forbidden statement of an answered case, by its position in the case, written by the
-- scoring with word overlap's result for a required one. The judge's verdict settles it, unless it disagrees with
-- word overlap: then it waits for a second judge, who is never shown either.
CREATE TABLE eval_verdict (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    scoring_id     UUID NOT NULL,
    case_id        UUID NOT NULL,
    kind           TEXT NOT NULL CHECK (kind IN ('REQUIRED', 'FORBIDDEN')),
    position       INTEGER NOT NULL CHECK (position >= 0),
    judge_verdict  BOOLEAN,                                                         -- the judge's; null until judged
    judge_reason   TEXT,
    overlap        BOOLEAN,                                                         -- word overlap's, for a required statement only
    verdict        BOOLEAN,                                                         -- the settled verdict; null until judged, or while it waits
    reason         TEXT,
    decided_by     TEXT,                                                            -- the judge's name, or the second judge's
    FOREIGN KEY (scoring_id, case_id) REFERENCES eval_answer_score (scoring_id, case_id) ON DELETE CASCADE,
    UNIQUE (scoring_id, case_id, kind, position),
    CHECK ((verdict IS NULL) = (decided_by IS NULL)),
    CHECK ((verdict IS NULL) = (reason IS NULL)),
    CHECK ((judge_verdict IS NULL) = (judge_reason IS NULL)),
    CHECK (judge_verdict IS NOT NULL OR verdict IS NULL),
    CHECK ((kind = 'REQUIRED') = (overlap IS NOT NULL))
);

-- What waits for the second judge.
CREATE INDEX eval_verdict_waiting ON eval_verdict (scoring_id, case_id) WHERE verdict IS NULL AND judge_verdict IS NOT NULL;
