-- Agent runs of every mode (ADR 100): an agent run takes one agent in any mode, asks each case once, and plays a case
-- that holds facts back with the simulated user. Stored Agentic runs become agent runs.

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
    ADD CONSTRAINT eval_run_agent CHECK ((kind = 'AGENT') = (agent_id IS NOT NULL));

-- The simulated user's replies in a case that holds facts back; stored cases had none.
ALTER TABLE eval_agent_case
    ADD COLUMN turns INTEGER NOT NULL DEFAULT 0 CHECK (turns >= 0);

-- The trajectory is not measured for a Naive or Hybrid answer, so it may be null: all three or none.
ALTER TABLE eval_answer_score
    ALTER COLUMN tools_used DROP NOT NULL,
    ALTER COLUMN steps DROP NOT NULL,
    ALTER COLUMN calls_wasted DROP NOT NULL,
    ADD CONSTRAINT eval_answer_score_trajectory
        CHECK ((tools_used IS NULL) = (steps IS NULL) AND (steps IS NULL) = (calls_wasted IS NULL));
