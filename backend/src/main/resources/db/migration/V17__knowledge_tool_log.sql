-- The knowledge tools of Agentic mode log each search or read that returned (change agentic-mode): one more kind
-- beside the fixed retrieval and the data tools. Its rows use tool_message_id and tool_name, as DATA_TOOL rows do,
-- and leave record_ids null. Stored rows are unchanged.
ALTER TABLE retrieval_log DROP CONSTRAINT retrieval_log_kind_check;
ALTER TABLE retrieval_log ADD CONSTRAINT retrieval_log_kind_check
    CHECK (kind IN ('RETRIEVAL', 'DATA_TOOL', 'KNOWLEDGE_TOOL'));
