ALTER TABLE chat_messages
    ADD COLUMN IF NOT EXISTS source_citations JSONB DEFAULT '[]'::jsonb;

COMMENT ON COLUMN chat_messages.source_citations IS 'Persisted source citations shown for assistant messages after chat reload.';
