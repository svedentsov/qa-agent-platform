-- =====================================================
-- Расширение функционала тест-кейсов
-- =====================================================

-- -----------------------------------------------------
-- Избранные тест-кейсы
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS test_case_favorites
(
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    test_case_id UUID NOT NULL REFERENCES test_cases(id) ON DELETE CASCADE,
    user_id VARCHAR(255) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    UNIQUE (test_case_id, user_id)
);

CREATE INDEX IF NOT EXISTS idx_test_case_favorites_user ON test_case_favorites (user_id);
CREATE INDEX IF NOT EXISTS idx_test_case_favorites_case ON test_case_favorites (test_case_id);

-- -----------------------------------------------------
-- Сохранённые фильтры
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS test_case_saved_filters
(
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID REFERENCES test_case_projects(id) ON DELETE CASCADE,
    user_id VARCHAR(255) NOT NULL,
    name VARCHAR(255) NOT NULL,
    description TEXT,
    filter_config JSONB NOT NULL,
    is_public BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_saved_filters_user ON test_case_saved_filters (user_id);
CREATE INDEX IF NOT EXISTS idx_saved_filters_project ON test_case_saved_filters (project_id);

-- -----------------------------------------------------
-- История экспорта/импорта
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS test_case_export_history
(
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE CASCADE,
    user_id VARCHAR(255) NOT NULL,
    export_type VARCHAR(50) NOT NULL,
    filter_config JSONB,
    test_case_ids UUID[],
    total_count INTEGER NOT NULL,
    file_path VARCHAR(1024),
    status VARCHAR(50) NOT NULL DEFAULT 'PENDING',
    error_message TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    completed_at TIMESTAMP WITH TIME ZONE
);

CREATE INDEX IF NOT EXISTS idx_export_history_project ON test_case_export_history (project_id);
CREATE INDEX IF NOT EXISTS idx_export_history_user ON test_case_export_history (user_id);

CREATE TABLE IF NOT EXISTS test_case_import_history
(
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE CASCADE,
    user_id VARCHAR(255) NOT NULL,
    import_type VARCHAR(50) NOT NULL,
    file_name VARCHAR(512),
    total_count INTEGER,
    imported_count INTEGER DEFAULT 0,
    skipped_count INTEGER DEFAULT 0,
    error_count INTEGER DEFAULT 0,
    error_details JSONB,
    status VARCHAR(50) NOT NULL DEFAULT 'PENDING',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    completed_at TIMESTAMP WITH TIME ZONE
);

CREATE INDEX IF NOT EXISTS idx_import_history_project ON test_case_import_history (project_id);
CREATE INDEX IF NOT EXISTS idx_import_history_user ON test_case_import_history (user_id);

-- -----------------------------------------------------
-- Метрики выполнения тест-кейсов
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS test_case_execution_metrics
(
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    test_case_id UUID NOT NULL REFERENCES test_cases(id) ON DELETE CASCADE,
    total_executions INTEGER NOT NULL DEFAULT 0,
    passed_count INTEGER NOT NULL DEFAULT 0,
    failed_count INTEGER NOT NULL DEFAULT 0,
    blocked_count INTEGER NOT NULL DEFAULT 0,
    skipped_count INTEGER NOT NULL DEFAULT 0,
    avg_duration_seconds FLOAT,
    min_duration_seconds FLOAT,
    max_duration_seconds FLOAT,
    last_execution_at TIMESTAMP WITH TIME ZONE,
    last_result VARCHAR(50),
    flaky_score FLOAT DEFAULT 0,
    stability_trend VARCHAR(50),
    calculated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_execution_metrics_case ON test_case_execution_metrics (test_case_id);
CREATE INDEX IF NOT EXISTS idx_execution_metrics_flaky ON test_case_execution_metrics (flaky_score DESC);

-- -----------------------------------------------------
-- Аналитика по проектам
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS test_case_project_analytics
(
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE CASCADE UNIQUE,
    total_test_cases INTEGER NOT NULL DEFAULT 0,
    active_test_cases INTEGER NOT NULL DEFAULT 0,
    draft_test_cases INTEGER NOT NULL DEFAULT 0,
    archived_test_cases INTEGER NOT NULL DEFAULT 0,
    automated_test_cases INTEGER NOT NULL DEFAULT 0,
    total_runs INTEGER NOT NULL DEFAULT 0,
    completed_runs INTEGER NOT NULL DEFAULT 0,
    active_runs INTEGER NOT NULL DEFAULT 0,
    total_suites INTEGER NOT NULL DEFAULT 0,
    total_defects INTEGER NOT NULL DEFAULT 0,
    open_defects INTEGER NOT NULL DEFAULT 0,
    avg_pass_rate FLOAT DEFAULT 0,
    avg_execution_time_seconds FLOAT,
    coverage_percentage FLOAT DEFAULT 0,
    flaky_tests_count INTEGER DEFAULT 0,
    stale_tests_count INTEGER DEFAULT 0,
    last_run_at TIMESTAMP WITH TIME ZONE,
    last_calculated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_project_analytics_project ON test_case_project_analytics (project_id);

-- -----------------------------------------------------
-- Теги тест-кейсов (нормализованные)
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS test_case_tags
(
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID REFERENCES test_case_projects(id) ON DELETE CASCADE,
    name VARCHAR(100) NOT NULL,
    color VARCHAR(20),
    description TEXT,
    usage_count INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_test_case_tags_unique_name_per_project ON test_case_tags (COALESCE(project_id, '00000000-0000-0000-0000-000000000000'::UUID), name);
CREATE INDEX IF NOT EXISTS idx_test_case_tags_name ON test_case_tags (name);
CREATE INDEX IF NOT EXISTS idx_test_case_tags_project ON test_case_tags (project_id);

-- Связующая таблица
CREATE TABLE IF NOT EXISTS test_case_tag_bindings
(
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    test_case_id UUID NOT NULL REFERENCES test_cases(id) ON DELETE CASCADE,
    tag_id UUID NOT NULL REFERENCES test_case_tags(id) ON DELETE CASCADE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    UNIQUE (test_case_id, tag_id)
);

CREATE INDEX IF NOT EXISTS idx_tag_bindings_case ON test_case_tag_bindings (test_case_id);
CREATE INDEX IF NOT EXISTS idx_tag_bindings_tag ON test_case_tag_bindings (tag_id);

-- -----------------------------------------------------
-- Метки/лейблы для организации
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS test_case_labels
(
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE CASCADE,
    name VARCHAR(100) NOT NULL,
    color VARCHAR(20) NOT NULL DEFAULT '#6c757d',
    icon VARCHAR(50),
    description TEXT,
    priority INTEGER DEFAULT 0,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    UNIQUE (project_id, name)
);

CREATE INDEX IF NOT EXISTS idx_labels_project ON test_case_labels (project_id);

CREATE TABLE IF NOT EXISTS test_case_label_bindings
(
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    test_case_id UUID NOT NULL REFERENCES test_cases(id) ON DELETE CASCADE,
    label_id UUID NOT NULL REFERENCES test_case_labels(id) ON DELETE CASCADE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    UNIQUE (test_case_id, label_id)
);

CREATE INDEX IF NOT EXISTS idx_label_bindings_case ON test_case_label_bindings (test_case_id);

-- -----------------------------------------------------
-- Расширение таблицы тест-кейсов
-- -----------------------------------------------------
ALTER TABLE test_cases ADD COLUMN IF NOT EXISTS estimated_duration_minutes INTEGER;
ALTER TABLE test_cases ADD COLUMN IF NOT EXISTS complexity VARCHAR(50);
ALTER TABLE test_cases ADD COLUMN IF NOT EXISTS automation_status VARCHAR(50) DEFAULT 'NOT_AUTOMATED';
ALTER TABLE test_cases ADD COLUMN IF NOT EXISTS automation_notes TEXT;
ALTER TABLE test_cases ADD COLUMN IF NOT EXISTS last_executed_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE test_cases ADD COLUMN IF NOT EXISTS last_execution_status VARCHAR(50);
ALTER TABLE test_cases ADD COLUMN IF NOT EXISTS execution_count INTEGER DEFAULT 0;
ALTER TABLE test_cases ADD COLUMN IF NOT EXISTS owner VARCHAR(255);
ALTER TABLE test_cases ADD COLUMN IF NOT EXISTS reviewer VARCHAR(255);
ALTER TABLE test_cases ADD COLUMN IF NOT EXISTS custom_fields JSONB;

-- -----------------------------------------------------
-- Таблица для операций массового редактирования
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS test_case_bulk_operations
(
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE CASCADE,
    user_id VARCHAR(255) NOT NULL,
    operation_type VARCHAR(100) NOT NULL,
    target_ids UUID[] NOT NULL,
    operation_config JSONB NOT NULL,
    total_count INTEGER NOT NULL,
    processed_count INTEGER DEFAULT 0,
    success_count INTEGER DEFAULT 0,
    error_count INTEGER DEFAULT 0,
    error_details JSONB,
    status VARCHAR(50) NOT NULL DEFAULT 'PENDING',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    started_at TIMESTAMP WITH TIME ZONE,
    completed_at TIMESTAMP WITH TIME ZONE
);

CREATE INDEX IF NOT EXISTS idx_bulk_operations_project ON test_case_bulk_operations (project_id);
CREATE INDEX IF NOT EXISTS idx_bulk_operations_user ON test_case_bulk_operations (user_id);
CREATE INDEX IF NOT EXISTS idx_bulk_operations_status ON test_case_bulk_operations (status);

-- -----------------------------------------------------
-- Представления для аналитики
-- -----------------------------------------------------
CREATE OR REPLACE VIEW test_case_statistics_view AS
SELECT 
    tc.id,
    tc.project_id,
    tc.title,
    tc.status,
    tc.priority,
    tc.type,
    tc.automated,
    tc.automation_status,
    tc.execution_count,
    tc.last_executed_at,
    tc.last_execution_status,
    tc.created_at,
    tc.updated_at,
    p.name as project_name,
    COALESCE(ec.total_executions, 0) as total_executions,
    COALESCE(ec.passed_count, 0) as passed_count,
    COALESCE(ec.failed_count, 0) as failed_count,
    CASE 
        WHEN ec.total_executions > 0 
        THEN ROUND((ec.passed_count::NUMERIC / ec.total_executions::NUMERIC) * 100, 2)
        ELSE NULL 
    END as pass_rate,
    ec.flaky_score,
    ec.avg_duration_seconds,
    (SELECT COUNT(*) FROM test_case_favorites f WHERE f.test_case_id = tc.id) as favorites_count,
    (SELECT COUNT(*) FROM test_case_comments c WHERE c.test_case_id = tc.id) as comments_count,
    0 as open_defects_count
FROM test_cases tc
JOIN test_case_projects p ON tc.project_id = p.id
LEFT JOIN test_case_execution_metrics ec ON ec.test_case_id = tc.id;

-- -----------------------------------------------------
-- Триггеры для обновления счётчиков
-- -----------------------------------------------------
CREATE OR REPLACE FUNCTION update_tag_usage_count()
RETURNS TRIGGER AS $$
BEGIN
    IF TG_OP = 'INSERT' THEN
        UPDATE test_case_tags SET usage_count = usage_count + 1 WHERE id = NEW.tag_id;
    ELSIF TG_OP = 'DELETE' THEN
        UPDATE test_case_tags SET usage_count = GREATEST(usage_count - 1, 0) WHERE id = OLD.tag_id;
    END IF;
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER update_tag_usage_after_binding
AFTER INSERT OR DELETE ON test_case_tag_bindings
FOR EACH ROW EXECUTE FUNCTION update_tag_usage_count();

-- Триггер для обновления статистики проекта
CREATE OR REPLACE FUNCTION update_project_analytics()
RETURNS TRIGGER AS $$
BEGIN
    INSERT INTO test_case_project_analytics (project_id, total_test_cases, active_test_cases, draft_test_cases)
    SELECT 
        COALESCE(NEW.project_id, OLD.project_id),
        COUNT(*),
        COUNT(*) FILTER (WHERE status = 'ACTIVE'),
        COUNT(*) FILTER (WHERE status = 'DRAFT')
    FROM test_cases 
    WHERE project_id = COALESCE(NEW.project_id, OLD.project_id)
    ON CONFLICT (project_id) DO UPDATE SET
        total_test_cases = EXCLUDED.total_test_cases,
        active_test_cases = EXCLUDED.active_test_cases,
        draft_test_cases = EXCLUDED.draft_test_cases,
        last_calculated_at = NOW();
    
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER update_project_analytics_after_test_case
AFTER INSERT OR UPDATE OR DELETE ON test_cases
FOR EACH ROW EXECUTE FUNCTION update_project_analytics();
