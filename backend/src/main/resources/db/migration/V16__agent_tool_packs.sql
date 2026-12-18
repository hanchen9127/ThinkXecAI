-- The data tool packs an agent may use (ADR 083, 094): names of registered packs, empty for every existing agent.
-- Kept whatever the agent's RAG mode; only a mode that offers packs gives their tools to a run.
ALTER TABLE agent ADD COLUMN allowed_tool_packs JSONB NOT NULL DEFAULT '[]'::jsonb;
