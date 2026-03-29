-- Добавление метрик токенов и времени генерации в таблицу requirements
-- Аналогично V94 и V95 для test_cases

ALTER TABLE requirements
    ADD COLUMN IF NOT EXISTS input_tokens BIGINT,
    ADD COLUMN IF NOT EXISTS output_tokens BIGINT,
    ADD COLUMN IF NOT EXISTS generation_duration_ms BIGINT;

-- Комментарии к колонкам
COMMENT ON COLUMN requirements.input_tokens IS 'Количество входных токенов LLM при извлечении';
COMMENT ON COLUMN requirements.output_tokens IS 'Количество выходных токенов LLM при извлечении';
COMMENT ON COLUMN requirements.generation_duration_ms IS 'Время генерации в миллисекундах';