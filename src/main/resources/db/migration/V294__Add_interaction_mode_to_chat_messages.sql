ALTER TABLE chat_messages
    ADD COLUMN IF NOT EXISTS interaction_mode VARCHAR(16);

COMMENT ON COLUMN chat_messages.interaction_mode IS 'Explicit chat UI interaction mode used for the user turn: CHAT or AGENT.';
