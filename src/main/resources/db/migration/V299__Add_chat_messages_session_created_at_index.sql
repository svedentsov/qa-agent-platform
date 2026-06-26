CREATE INDEX IF NOT EXISTS idx_chat_messages_session_created_at_desc
    ON chat_messages (session_id, created_at DESC);
