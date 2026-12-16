-- A new agent without a mode gets Hybrid (ADR 090), which finds more than Naive. Stored agents keep their mode.
ALTER TABLE agent ALTER COLUMN rag_mode SET DEFAULT 'HYBRID';
