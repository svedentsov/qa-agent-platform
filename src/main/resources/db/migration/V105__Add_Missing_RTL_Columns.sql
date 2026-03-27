-- Добавляем недостающие колонки в таблицу requirement_test_case_links
DO
$$
BEGIN
    IF
NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name = 'requirement_test_case_links' AND column_name = 'created_by') THEN
ALTER TABLE requirement_test_case_links
    ADD COLUMN created_by VARCHAR(255);
END IF;
    IF
NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name = 'requirement_test_case_links' AND column_name = 'created_at') THEN
ALTER TABLE requirement_test_case_links
    ADD COLUMN created_at TIMESTAMPTZ DEFAULT NOW();
END IF;
    IF
NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name = 'requirement_test_case_links' AND column_name = 'updated_at') THEN
ALTER TABLE requirement_test_case_links
    ADD COLUMN updated_at TIMESTAMPTZ DEFAULT NOW();
END IF;
END $$;