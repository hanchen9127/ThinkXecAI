-- Temperature and topP are sent with every model call and narrowed to what every chat model accepts (ADR 076):
-- Qwen refuses a temperature of 2, DeepSeek a topP of 0. An agent stored at such a value would fail every run,
-- so it moves to the nearest value the agent form offers. Every other value stays, and updated_at is left as it
-- is: nobody edited the agent.
UPDATE agent
SET chat_options = chat_options
        || CASE WHEN (chat_options->>'temperature')::float8 >= 2 THEN '{"temperature": 1.9}'::jsonb ELSE '{}'::jsonb END
        || CASE WHEN (chat_options->>'topP')::float8 <= 0 THEN '{"topP": 0.05}'::jsonb ELSE '{}'::jsonb END
WHERE (chat_options->>'temperature')::float8 >= 2
   OR (chat_options->>'topP')::float8 <= 0;
