ALTER TABLE chat_messages ADD COLUMN IF NOT EXISTS attachments JSONB;

COMMENT ON COLUMN chat_messages.attachments IS 'Список прикрепленных ресурсов (файлов, страниц знаний) в формате [{"id": "...", "name": "...", "type": "FILE|KNOWLEDGE"}]';