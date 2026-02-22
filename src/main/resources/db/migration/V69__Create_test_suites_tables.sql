-- =====================================================
-- Таблицы для тестовых наборов (Test Suites)
-- Группировка тест-кейсов для организации тестирования
-- =====================================================

-- -----------------------------------------------------
-- Тестовые наборы
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS test_suites
(
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE CASCADE,
    parent_suite_id UUID REFERENCES test_suites(id) ON DELETE SET NULL,
    
    -- Основные поля
    name VARCHAR(512) NOT NULL,
    description TEXT,
    type VARCHAR(50) NOT NULL DEFAULT 'FUNCTIONAL', -- FUNCTIONAL, REGRESSION, SMOKE, INTEGRATION, E2E, PERFORMANCE, SECURITY
    
    -- Статус и метаданные
    status VARCHAR(50) NOT NULL DEFAULT 'DRAFT', -- DRAFT, ACTIVE, ARCHIVED
    priority INTEGER DEFAULT 0, -- для сортировки
    
    -- Настройки
    estimated_duration_minutes INTEGER, -- оценка времени выполнения
    tags TEXT[],
    
    -- Метрики (кэшированные)
    test_case_count INTEGER DEFAULT 0,
    last_run_at TIMESTAMP WITH TIME ZONE,
    last_run_status VARCHAR(50), -- PASSED, FAILED, PARTIAL, NOT_RUN
    
    -- Аудит
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_by VARCHAR(255),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_test_suites_project ON test_suites(project_id);
CREATE INDEX IF NOT EXISTS idx_test_suites_parent ON test_suites(parent_suite_id);
CREATE INDEX IF NOT EXISTS idx_test_suites_status ON test_suites(status);
CREATE INDEX IF NOT EXISTS idx_test_suites_type ON test_suites(type);

-- -----------------------------------------------------
-- Элементы тестового набора (связь с тест-кейсами)
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS test_suite_items
(
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    suite_id UUID NOT NULL REFERENCES test_suites(id) ON DELETE CASCADE,
    test_case_id UUID NOT NULL REFERENCES test_cases(id) ON DELETE CASCADE,
    
    -- Порядок и настройки
    sort_order INTEGER NOT NULL DEFAULT 0,
    is_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    
    -- Переопределения для конкретного набора
    custom_priority VARCHAR(50), -- переопределение приоритета
    custom_test_data JSONB, -- переопределение тестовых данных
    notes TEXT, -- заметки для этого набора
    
    -- Аудит
    added_by VARCHAR(255) NOT NULL,
    added_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    
    UNIQUE(suite_id, test_case_id)
);

CREATE INDEX IF NOT EXISTS idx_test_suite_items_suite ON test_suite_items(suite_id);
CREATE INDEX IF NOT EXISTS idx_test_suite_items_test_case ON test_suite_items(test_case_id);
CREATE INDEX IF NOT EXISTS idx_test_suite_items_order ON test_suite_items(suite_id, sort_order);

-- -----------------------------------------------------
-- Триггер для обновления updated_at
-- -----------------------------------------------------
CREATE TRIGGER update_test_suites_updated_at
    BEFORE UPDATE ON test_suites
    FOR EACH ROW
    EXECUTE FUNCTION update_updated_at_column();

-- -----------------------------------------------------
-- Функция для обновления счётчика тест-кейсов
-- -----------------------------------------------------
CREATE OR REPLACE FUNCTION update_suite_test_case_count()
RETURNS TRIGGER AS $$
BEGIN
    IF TG_OP = 'INSERT' THEN
        UPDATE test_suites SET test_case_count = test_case_count + 1 WHERE id = NEW.suite_id;
        RETURN NEW;
    ELSIF TG_OP = 'DELETE' THEN
        UPDATE test_suites SET test_case_count = GREATEST(test_case_count - 1, 0) WHERE id = OLD.suite_id;
        RETURN OLD;
    END IF;
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER update_suite_count_on_item_change
    AFTER INSERT OR DELETE ON test_suite_items
    FOR EACH ROW
    EXECUTE FUNCTION update_suite_test_case_count();

-- -----------------------------------------------------
-- Представление для удобства
-- -----------------------------------------------------
CREATE OR REPLACE VIEW test_suites_with_stats AS
SELECT 
    ts.*,
    p.name as project_name,
    ps.name as parent_suite_name,
    (SELECT COUNT(*) FROM test_suite_items WHERE suite_id = ts.id AND is_enabled = TRUE) as enabled_count,
    (SELECT COUNT(*) FROM test_suite_items WHERE suite_id = ts.id AND is_enabled = FALSE) as disabled_count
FROM test_suites ts
JOIN test_case_projects p ON ts.project_id = p.id
LEFT JOIN test_suites ps ON ts.parent_suite_id = ps.id;