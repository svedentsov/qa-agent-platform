-- Добавление колонок для хранения метрик токенов в тест-кейсах
ALTER TABLE test_cases 
ADD COLUMN IF NOT EXISTS input_tokens BIGINT DEFAULT 0,
ADD COLUMN IF NOT EXISTS output_tokens BIGINT DEFAULT 0;

-- Комментарии к колонкам
COMMENT ON COLUMN test_cases.input_tokens IS 'Количество входных токенов, затраченных на генерацию';
COMMENT ON COLUMN test_cases.output_tokens IS 'Количество выходных токенов, затраченных на генерацию';