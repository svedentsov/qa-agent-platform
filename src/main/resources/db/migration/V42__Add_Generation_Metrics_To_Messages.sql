-- Добавляем колонки для хранения метрик генерации в таблицу сообщений
ALTER TABLE chat_messages
    ADD COLUMN IF NOT EXISTS model_name VARCHAR(255),
    ADD COLUMN IF NOT EXISTS total_tokens INTEGER,
    ADD COLUMN IF NOT EXISTS duration_ms BIGINT;

COMMENT ON COLUMN chat_messages.model_name IS 'Название модели, использованной для генерации';
COMMENT ON COLUMN chat_messages.total_tokens IS 'Общее количество затраченных токенов (prompt + completion)';
COMMENT ON COLUMN chat_messages.duration_ms IS 'Время, затраченное на генерацию (в миллисекундах)';