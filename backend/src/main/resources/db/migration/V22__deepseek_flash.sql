-- The DeepSeek chat model is named deepseek-flash (ADR 100): DeepSeek lists it under that name, and deepseek-chat
-- is an alias it may point at another model. Stored agents on deepseek-chat move to the new name; updated_at is
-- left as it was, since no one edited them. A run's agent snapshot keeps the name it was asked under.
UPDATE agent SET model = 'deepseek-flash' WHERE model = 'deepseek-chat';
