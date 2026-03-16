-- Таблица для хранения истории сессий сканирования на дубликаты
CREATE TABLE IF NOT EXISTS duplicate_scan_sessions
(
    id
    UUID
    PRIMARY
    KEY
    DEFAULT
    gen_random_uuid
(
),
    project_id UUID REFERENCES test_case_projects
(
    id
) ON DELETE CASCADE,
    status VARCHAR
(
    50
) NOT NULL DEFAULT 'PENDING',
    total_scanned INTEGER DEFAULT 0,
    duplicates_found INTEGER DEFAULT 0,
    similarity_threshold DOUBLE PRECISION DEFAULT 0.7,
    include_actions BOOLEAN DEFAULT true,
    auto_apply BOOLEAN DEFAULT false,
    started_at TIMESTAMP WITH TIME ZONE,
    completed_at TIMESTAMP
  WITH TIME ZONE,
      duration_ms BIGINT,
      error_message TEXT,
      created_by VARCHAR (255),
    created_at TIMESTAMP
  WITH TIME ZONE DEFAULT NOW()
    );

-- Индексы для быстрого поиска
CREATE INDEX idx_duplicate_scan_sessions_project_id ON duplicate_scan_sessions (project_id);
CREATE INDEX idx_duplicate_scan_sessions_status ON duplicate_scan_sessions (status);
CREATE INDEX idx_duplicate_scan_sessions_created_at ON duplicate_scan_sessions (created_at DESC);

-- Добавляем колонку session_id в test_case_pairs для связи со сессией сканирования
ALTER TABLE test_case_pairs
    ADD COLUMN IF NOT EXISTS scan_session_id UUID REFERENCES duplicate_scan_sessions(id) ON DELETE SET NULL;

-- Добавляем колонку category для классификации пар
ALTER TABLE test_case_pairs
    ADD COLUMN IF NOT EXISTS category VARCHAR (50);

-- Добавляем колонку differences для хранения различий
ALTER TABLE test_case_pairs
    ADD COLUMN IF NOT EXISTS differences JSONB;

-- Добавляем колонку recommended_action для хранения рекомендуемого действия
ALTER TABLE test_case_pairs
    ADD COLUMN IF NOT EXISTS recommended_action VARCHAR (50);

-- Индекс для поиска пар по сессии
CREATE INDEX IF NOT EXISTS idx_test_case_pairs_scan_session_id ON test_case_pairs(scan_session_id);

-- Индекс для поиска по категории схожести
CREATE INDEX IF NOT EXISTS idx_test_case_pairs_category ON test_case_pairs(category);

-- Комментарии к таблице
COMMENT
ON TABLE duplicate_scan_sessions IS 'История сессий сканирования тест-кейсов на дубликаты';
COMMENT
ON COLUMN duplicate_scan_sessions.status IS 'Статус сессии: PENDING, IN_PROGRESS, COMPLETED, FAILED, CANCELLED';
COMMENT
ON COLUMN duplicate_scan_sessions.similarity_threshold IS 'Порог схожести для определения дубликатов (0.1-1.0)';
COMMENT
ON COLUMN test_case_pairs.category IS 'Категория схожести: EXACT_DUPLICATE, SEMANTIC_DUPLICATE, HIGHLY_SIMILAR, SIMILAR, RELATED';
COMMENT
ON COLUMN test_case_pairs.recommended_action IS 'Рекомендуемое действие: MERGE, DEPRECATE, KEEP_BOTH, LINK_AS_RELATED, NEEDS_REVIEW';