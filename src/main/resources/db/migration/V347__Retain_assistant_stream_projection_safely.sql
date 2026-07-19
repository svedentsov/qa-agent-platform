-- V343 is a replay projection. It may be removed only after the canonical V346 journal has
-- produced an owner/session-scoped cursor tombstone. Preserve direct append-only protection
-- while allowing the database-owned ON DELETE CASCADE from an eligible parent stream delete.
CREATE OR REPLACE FUNCTION prevent_assistant_turn_event_mutation()
RETURNS TRIGGER AS $$
BEGIN
    IF TG_OP = 'DELETE' AND NOT EXISTS (
        SELECT 1
          FROM assistant_event_streams stream
         WHERE stream.stream_id = OLD.stream_id
    ) THEN
        RETURN OLD;
    END IF;
    RAISE EXCEPTION 'assistant turn event journal is append-only';
END;
$$ LANGUAGE plpgsql;

CREATE INDEX IF NOT EXISTS idx_assistant_event_stream_terminal_retention
    ON assistant_event_streams (terminal_at, stream_id)
    WHERE status NOT IN ('RUNNING', 'PENDING_APPROVAL', 'RESUME_PENDING');
