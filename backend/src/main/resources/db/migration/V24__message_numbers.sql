-- Each saved message takes the next number of its session (ADR 103): a chat that reconnects reads the messages
-- after the highest number it has.

ALTER TABLE chat_session ADD COLUMN last_seq BIGINT NOT NULL DEFAULT 0 CHECK (last_seq >= 0);
ALTER TABLE chat_message ADD COLUMN seq BIGINT;

-- Messages stored so far, numbered in the order the list has always given them.
UPDATE chat_message m SET seq = numbered.seq
FROM (SELECT id, row_number() OVER (PARTITION BY session_id ORDER BY created_at, id) AS seq FROM chat_message) numbered
WHERE m.id = numbered.id;
UPDATE chat_session s SET last_seq = counted.last_seq
FROM (SELECT session_id, max(seq) AS last_seq FROM chat_message GROUP BY session_id) counted
WHERE s.id = counted.session_id;

-- Every insert takes its number here, from any path that saves a message. The UPDATE takes the session row's
-- FOR NO KEY UPDATE lock, the lock both saves already hold (ADR 037), so numbers follow the order messages are
-- saved in, and a number is never given twice, even after a deletion.
CREATE FUNCTION chat_message_next_seq() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    UPDATE chat_session SET last_seq = last_seq + 1 WHERE id = NEW.session_id RETURNING last_seq INTO NEW.seq;
    RETURN NEW;
END;
$$;

CREATE TRIGGER chat_message_seq BEFORE INSERT ON chat_message
    FOR EACH ROW EXECUTE FUNCTION chat_message_next_seq();

ALTER TABLE chat_message ALTER COLUMN seq SET NOT NULL;
ALTER TABLE chat_message ADD CONSTRAINT chat_message_session_seq UNIQUE (session_id, seq);
