-- Добавляем колонку tsvector и GIN-индекс для полнотекстового поиска по ИМЕНАМ чатов
ALTER TABLE chat_sessions ADD COLUMN IF NOT EXISTS name_tsv tsvector;

CREATE OR REPLACE FUNCTION update_chat_sessions_tsv()
RETURNS TRIGGER AS $$
BEGIN
    -- Используем ту же конфигурацию, что и для контента, для консистентности
    NEW.name_tsv := to_tsvector('public.russian_nostop', NEW.chat_name);
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS tsvectorupdate_sessions ON chat_sessions;
CREATE TRIGGER tsvectorupdate_sessions
BEFORE INSERT OR UPDATE ON chat_sessions
FOR EACH ROW EXECUTE FUNCTION update_chat_sessions_tsv();

CREATE INDEX IF NOT EXISTS idx_sessions_name_tsv ON chat_sessions USING GIN(name_tsv);
UPDATE chat_sessions SET name_tsv = to_tsvector('public.russian_nostop', chat_name) WHERE name_tsv IS NULL;


-- Добавляем колонку tsvector и GIN-индекс для полнотекстового поиска по СОДЕРЖИМОМУ сообщений
ALTER TABLE chat_messages ADD COLUMN IF NOT EXISTS content_tsv tsvector;

CREATE OR REPLACE FUNCTION update_chat_messages_tsv()
RETURNS TRIGGER AS $$
BEGIN
    NEW.content_tsv := to_tsvector('public.russian_nostop', NEW.content);
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS tsvectorupdate_messages ON chat_messages;
CREATE TRIGGER tsvectorupdate_messages
BEFORE INSERT OR UPDATE ON chat_messages
FOR EACH ROW EXECUTE FUNCTION update_chat_messages_tsv();

CREATE INDEX IF NOT EXISTS idx_messages_content_tsv ON chat_messages USING GIN(content_tsv);
UPDATE chat_messages SET content_tsv = to_tsvector('public.russian_nostop', content) WHERE content_tsv IS NULL;