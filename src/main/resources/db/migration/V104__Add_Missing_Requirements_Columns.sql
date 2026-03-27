-- Добавляем недостающие колонки в таблицу requirements
DO
$$
BEGIN
    IF
NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name = 'requirements' AND column_name = 'created_by') THEN
ALTER TABLE requirements
    ADD COLUMN created_by VARCHAR(255);
END IF;
    IF
NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name = 'requirements' AND column_name = 'created_at') THEN
ALTER TABLE requirements
    ADD COLUMN created_at TIMESTAMPTZ DEFAULT NOW();
END IF;
    IF
NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name = 'requirements' AND column_name = 'updated_by') THEN
ALTER TABLE requirements
    ADD COLUMN updated_by VARCHAR(255);
END IF;
    IF
NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name = 'requirements' AND column_name = 'updated_at') THEN
ALTER TABLE requirements
    ADD COLUMN updated_at TIMESTAMPTZ DEFAULT NOW();
END IF;
END $$;