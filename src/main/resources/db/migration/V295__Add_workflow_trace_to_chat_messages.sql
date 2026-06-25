ALTER TABLE chat_messages
    ADD COLUMN IF NOT EXISTS workflow_trace JSONB;

COMMENT ON COLUMN chat_messages.workflow_trace IS 'Agent workflow trace events shown in chat UI.';
