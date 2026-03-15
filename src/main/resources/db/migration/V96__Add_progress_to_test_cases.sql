-- Добавляем колонку progress для отслеживания прогресса детализации/обогащения тест-кейсов
ALTER TABLE test_cases ADD COLUMN IF NOT EXISTS progress INTEGER DEFAULT 0;

-- Добавляем комментарий к колонке
COMMENT ON COLUMN test_cases.progress IS 'Прогресс детализации/обогащения тест-кейса (0-100)';

-- Создаем индекс для сортировки по progress
CREATE INDEX IF NOT EXISTS idx_test_cases_progress ON test_cases(progress);