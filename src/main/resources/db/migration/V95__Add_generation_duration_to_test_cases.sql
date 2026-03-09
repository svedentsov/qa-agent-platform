-- Добавление колонки для хранения времени генерации тест-кейса
ALTER TABLE test_cases 
ADD COLUMN IF NOT EXISTS generation_duration_ms BIGINT DEFAULT 0;

-- Комментарий к колонке
COMMENT ON COLUMN test_cases.generation_duration_ms IS 'Время генерации тест-кейса в миллисекундах';