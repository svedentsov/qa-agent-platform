-- Таблица для хранения истории объединений тест-кейсов
CREATE TABLE IF NOT EXISTS test_case_merge_records (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL,
    merged_test_case_id UUID NOT NULL,
    source_test_case_ids JSONB NOT NULL,
    source_test_case_titles JSONB,
    merge_reason TEXT,
    merged_by VARCHAR(255),
    merged_at TIMESTAMP WITH TIME ZONE DEFAULT NOW(),
    can_rollback BOOLEAN DEFAULT true,
    rolled_back_at TIMESTAMP WITH TIME ZONE,
    rolled_back_by VARCHAR(255),
    
    CONSTRAINT fk_merge_records_project 
        FOREIGN KEY (project_id) REFERENCES test_case_projects(id) ON DELETE CASCADE,
    CONSTRAINT fk_merge_records_test_case 
        FOREIGN KEY (merged_test_case_id) REFERENCES test_cases(id) ON DELETE CASCADE
);

-- Индексы для быстрого поиска
CREATE INDEX IF NOT EXISTS idx_merge_records_project ON test_case_merge_records(project_id);
CREATE INDEX IF NOT EXISTS idx_merge_records_merged_tc ON test_case_merge_records(merged_test_case_id);
CREATE INDEX IF NOT EXISTS idx_merge_records_merged_at ON test_case_merge_records(merged_at DESC);

-- Комментарии к таблице
COMMENT ON TABLE test_case_merge_records IS 'История объединений тест-кейсов';
COMMENT ON COLUMN test_case_merge_records.id IS 'Уникальный идентификатор записи';
COMMENT ON COLUMN test_case_merge_records.project_id IS 'ID проекта';
COMMENT ON COLUMN test_case_merge_records.merged_test_case_id IS 'ID созданного объединённого тест-кейса';
COMMENT ON COLUMN test_case_merge_records.source_test_case_ids IS 'JSON массив ID исходных тест-кейсов';
COMMENT ON COLUMN test_case_merge_records.source_test_case_titles IS 'JSON массив заголовков исходных тест-кейсов';
COMMENT ON COLUMN test_case_merge_records.merge_reason IS 'Причина объединения';
COMMENT ON COLUMN test_case_merge_records.merged_by IS 'Кто выполнил объединение';
COMMENT ON COLUMN test_case_merge_records.merged_at IS 'Время объединения';
COMMENT ON COLUMN test_case_merge_records.can_rollback IS 'Можно ли откатить объединение';
COMMENT ON COLUMN test_case_merge_records.rolled_back_at IS 'Время отката (если был)';
COMMENT ON COLUMN test_case_merge_records.rolled_back_by IS 'Кто откатил объединение';