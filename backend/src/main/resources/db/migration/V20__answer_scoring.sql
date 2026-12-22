-- Scoring a completed Agentic run's stored answers (ADR 099): a judge model's verdicts, word overlap, and the
-- trajectory by rule. A run can be scored several times; the run's own rows never change. Pass, shares and means are
-- read from these rows, never stored, so a verdict the second judge settles later cannot leave them stale.

CREATE TABLE eval_scoring (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id          UUID NOT NULL REFERENCES eval_run(id) ON DELETE CASCADE,
    judge_model     TEXT NOT NULL,
    prompt_version  INTEGER NOT NULL CHECK (prompt_version > 0),
    support_kbs     JSONB,                                                          -- array of knowledge base ids; null when no support corpus was set
    status          TEXT NOT NULL CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED', 'STOPPED')),
    reason          TEXT,                                                           -- FAILED only
    cases_total     INTEGER NOT NULL CHECK (cases_total >= 0),
    cases_done      INTEGER NOT NULL DEFAULT 0 CHECK (cases_done BETWEEN 0 AND cases_total),
    judge_calls     INTEGER NOT NULL DEFAULT 0 CHECK (judge_calls >= 0),
    judge_tokens    BIGINT CHECK (judge_tokens >= 0),                               -- null while no judge call reported usage
    started_at      TIMESTAMP NOT NULL DEFAULT now(),
    finished_at     TIMESTAMP,
    CHECK ((status = 'RUNNING') = (finished_at IS NULL)),
    CHECK ((status = 'FAILED') = (reason IS NOT NULL))
);

CREATE INDEX eval_scoring_run ON eval_scoring (run_id, started_at);
CREATE UNIQUE INDEX eval_scoring_one_running ON eval_scoring (status) WHERE status = 'RUNNING';

-- One scored case. A case that ended without an answer has no claims and no faithfulness or relevancy. Counts are
-- {"counted", "total"}; steps are {"completed", "total", "concludes"}, the conclusion read with the statements.
CREATE TABLE eval_answer_score (
    scoring_id          UUID NOT NULL REFERENCES eval_scoring(id) ON DELETE CASCADE,
    case_id             UUID NOT NULL REFERENCES eval_case(id) ON DELETE CASCADE,
    answered            BOOLEAN NOT NULL,
    claims              JSONB,                                                      -- array of {text, relevant, supported}; null without an answer or while they wait
    faithfulness        JSONB,                                                      -- supported of all claims; null without claims or while it waits
    relevancy           JSONB,                                                      -- relevant of all claims; null without claims or while it waits
    tools_used          JSONB NOT NULL,
    steps               JSONB NOT NULL,
    calls_wasted        JSONB NOT NULL,
    only_support_cases  BOOLEAN,                                                    -- null when no support corpus was set
    PRIMARY KEY (scoring_id, case_id),
    CHECK (answered OR (claims IS NULL AND faithfulness IS NULL AND relevancy IS NULL))
);

CREATE INDEX eval_answer_score_case ON eval_answer_score (case_id);

-- Every verdict of a scored case: one per required and forbidden statement, by its position in the case, and one for
-- faithfulness and one for relevancy when the judge could not give them. A verdict still null waits for the second
-- judge. judge_verdict and overlap are what led to it; the second judge is never shown them.
CREATE TABLE eval_verdict (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    scoring_id     UUID NOT NULL,
    case_id        UUID NOT NULL,
    kind           TEXT NOT NULL CHECK (kind IN ('REQUIRED', 'FORBIDDEN', 'FAITHFULNESS', 'RELEVANCY')),
    position       INTEGER NOT NULL CHECK (position >= 0),                          -- 0 for faithfulness and relevancy
    judge_verdict  BOOLEAN,                                                         -- the judge's, for a statement; null when it gave none usable
    judge_reason   TEXT,
    overlap        BOOLEAN,                                                         -- word overlap's, for a required statement only
    verdict        JSONB,                                                           -- {"holds"} for a statement, {"counted", "total"} for a score; null while it waits
    reason         TEXT,
    decided_by     TEXT,                                                            -- the judge model's name, or the second judge's
    FOREIGN KEY (scoring_id, case_id) REFERENCES eval_answer_score (scoring_id, case_id) ON DELETE CASCADE,
    UNIQUE (scoring_id, case_id, kind, position),
    CHECK ((verdict IS NULL) = (decided_by IS NULL)),
    CHECK ((kind = 'REQUIRED') = (overlap IS NOT NULL)),
    CHECK (kind IN ('REQUIRED', 'FORBIDDEN') OR (position = 0 AND judge_verdict IS NULL AND judge_reason IS NULL))
);

-- What waits, in the order the second judge reads it.
CREATE INDEX eval_verdict_waiting ON eval_verdict (scoring_id, case_id) WHERE verdict IS NULL;
