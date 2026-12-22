-- Agent runs of every mode (ADR 100): an agent run takes one agent in any mode, asks each case 1 to 5 times, and plays
-- a case that holds facts back with the simulated user. Stored Agentic runs become agent runs of one repeat.

-- The run kind: AGENT for every agent run, the mode read from the run's stored agent.
DO $$
DECLARE
    name TEXT;
BEGIN
    FOR name IN SELECT conname FROM pg_constraint
                WHERE conrelid = 'eval_run'::regclass AND contype = 'c'
                  AND pg_get_constraintdef(oid) LIKE '%AGENTIC%'
    LOOP
        EXECUTE format('ALTER TABLE eval_run DROP CONSTRAINT %I', name);
    END LOOP;
END $$;

UPDATE eval_run SET kind = 'AGENT' WHERE kind = 'AGENTIC';

ALTER TABLE eval_run
    ADD CONSTRAINT eval_run_kind CHECK (kind IN ('RETRIEVAL', 'AGENT')),
    ADD CONSTRAINT eval_run_agent CHECK ((kind = 'AGENT') = (agent_id IS NOT NULL)),
    ADD COLUMN repeats INTEGER NOT NULL DEFAULT 1 CHECK (repeats BETWEEN 1 AND 5),  -- always 1 for a retrieval run
    ADD CONSTRAINT eval_run_repeats CHECK (kind = 'AGENT' OR repeats = 1);

-- Each repeat of a case is its own row and, for an agent run, its own session; stored rows are repeat 1.
ALTER TABLE eval_result
    ADD COLUMN repeat INTEGER NOT NULL DEFAULT 1 CHECK (repeat BETWEEN 1 AND 5),
    DROP CONSTRAINT eval_result_pkey,
    ADD PRIMARY KEY (run_id, case_id, strategy, repeat);

ALTER TABLE eval_agent_case
    ADD COLUMN repeat INTEGER NOT NULL DEFAULT 1 CHECK (repeat BETWEEN 1 AND 5),
    ADD COLUMN turns  INTEGER NOT NULL DEFAULT 0 CHECK (turns >= 0),                 -- the simulated user's replies
    DROP CONSTRAINT eval_agent_case_pkey,
    ADD PRIMARY KEY (run_id, case_id, repeat);

-- A scoring scores every repeat. The trajectory is not measured for a Naive or Hybrid answer, so it may be null.
ALTER TABLE eval_verdict
    DROP CONSTRAINT eval_verdict_scoring_id_case_id_fkey,
    DROP CONSTRAINT eval_verdict_scoring_id_case_id_kind_position_key,
    ADD COLUMN repeat INTEGER NOT NULL DEFAULT 1;

ALTER TABLE eval_answer_score
    ADD COLUMN repeat INTEGER NOT NULL DEFAULT 1 CHECK (repeat BETWEEN 1 AND 5),
    DROP CONSTRAINT eval_answer_score_pkey,
    ADD PRIMARY KEY (scoring_id, case_id, repeat),
    ALTER COLUMN tools_used DROP NOT NULL,
    ALTER COLUMN steps DROP NOT NULL,
    ALTER COLUMN calls_wasted DROP NOT NULL,
    ADD CONSTRAINT eval_answer_score_trajectory
        CHECK ((tools_used IS NULL) = (steps IS NULL) AND (steps IS NULL) = (calls_wasted IS NULL));

ALTER TABLE eval_verdict
    ADD FOREIGN KEY (scoring_id, case_id, repeat)
        REFERENCES eval_answer_score (scoring_id, case_id, repeat) ON DELETE CASCADE,
    ADD UNIQUE (scoring_id, case_id, repeat, kind, position);

DROP INDEX eval_verdict_waiting;
CREATE INDEX eval_verdict_waiting ON eval_verdict (scoring_id, case_id, repeat)
    WHERE verdict IS NULL AND judge_verdict IS NOT NULL;
