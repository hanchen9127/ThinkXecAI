-- The settings each of a run's strategies had when it was accepted (ADR 089): {"<strategy>": {"<setting>": number}}.
-- Null for runs from before they were recorded.
ALTER TABLE eval_run ADD COLUMN strategy_settings JSONB;
