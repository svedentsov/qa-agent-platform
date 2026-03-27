-- Исправление типа колонки metadata с JSONB на TEXT
-- Это необходимо для корректной работы Spring R2DBC с полем metadata

-- Изменяем тип колонки metadata
ALTER TABLE requirements ALTER COLUMN metadata TYPE TEXT USING metadata::TEXT;