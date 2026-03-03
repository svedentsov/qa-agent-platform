-- Таблица для хранения сгенерированных синтетических тестовых данных
CREATE TABLE IF NOT EXISTS synthetic_data (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    session_id UUID NOT NULL,
    project_id UUID,
    test_case_id UUID,
    data_type VARCHAR(100),
    data_json JSONB NOT NULL,
    record_count INTEGER DEFAULT 1,
    created_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP,
    created_by VARCHAR(255),
    metadata JSONB
);

-- Индексы для быстрого поиска
CREATE INDEX IF NOT EXISTS idx_synthetic_data_session_id ON synthetic_data(session_id);
CREATE INDEX IF NOT EXISTS idx_synthetic_data_project_id ON synthetic_data(project_id);
CREATE INDEX IF NOT EXISTS idx_synthetic_data_test_case_id ON synthetic_data(test_case_id);
CREATE INDEX IF NOT EXISTS idx_synthetic_data_data_type ON synthetic_data(data_type);
CREATE INDEX IF NOT EXISTS idx_synthetic_data_created_at ON synthetic_data(created_at);

-- Комментарии к таблице
COMMENT ON TABLE synthetic_data IS 'Сгенерированные синтетические тестовые данные';
COMMENT ON COLUMN synthetic_data.session_id IS 'ID сессии генерации';
COMMENT ON COLUMN synthetic_data.project_id IS 'ID проекта, для которого сгенерированы данные';
COMMENT ON COLUMN synthetic_data.test_case_id IS 'ID тест-кейса, к которому привязаны данные';
COMMENT ON COLUMN synthetic_data.data_type IS 'Тип данных (users, products, orders и т.д.)';
COMMENT ON COLUMN synthetic_data.data_json IS 'Сгенерированные данные в формате JSON';
COMMENT ON COLUMN synthetic_data.record_count IS 'Количество записей в наборе';
COMMENT ON COLUMN synthetic_data.created_at IS 'Дата и время создания';
COMMENT ON COLUMN synthetic_data.created_by IS 'Кто создал данные';
COMMENT ON COLUMN synthetic_data.metadata IS 'Дополнительные метаданные';