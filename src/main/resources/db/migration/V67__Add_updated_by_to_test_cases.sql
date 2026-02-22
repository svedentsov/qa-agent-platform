-- Добавляем колонку updated_by в таблицу test_cases
-- для отслеживания того, кто последним обновил тест-кейс

ALTER TABLE test_cases
    ADD COLUMN IF NOT EXISTS updated_by VARCHAR(255);

-- Комментарий к колонке
COMMENT ON COLUMN test_cases.updated_by IS 'ID пользователя, который последним обновил тест-кейс';