ALTER TABLE chat_messages ADD COLUMN IF NOT EXISTS prompt_usages JSONB;

COMMENT ON COLUMN chat_messages.prompt_usages IS 'Prompts applied to the user message in format [{"promptId":"...","promptName":"...","variables":{},"renderedContentHash":"..."}]';
