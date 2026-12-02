-- Each agent stores its RAG mode (ADR 071). PostgreSQL fills every existing row with the default, so agents
-- created before this migration run as Naive, as they did. No check constraint: the valid names are the
-- registered RagMode beans, and startup refuses a stored name that is not one (ADR 070, 071).
ALTER TABLE agent ADD COLUMN rag_mode TEXT NOT NULL DEFAULT 'NAIVE';
