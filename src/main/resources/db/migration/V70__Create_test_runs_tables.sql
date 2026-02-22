-- =====================================================
-- Таблицы для тестовых прогонов (Test Runs)
-- Выполнение тест-кейсов с результатами
-- =====================================================

-- -----------------------------------------------------
-- Тестовые прогоны
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS test_runs
(
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE CASCADE,
    suite_id UUID REFERENCES test_suites(id) ON DELETE SET NULL,
    
    -- Основные поля
    name VARCHAR(512) NOT NULL,
    description TEXT,
    type VARCHAR(50) NOT NULL DEFAULT 'MANUAL', -- MANUAL, AUTOMATED, MIXED
    
    -- Статус
    status VARCHAR(50) NOT NULL DEFAULT 'PLANNED', -- PLANNED, IN_PROGRESS, COMPLETED, CANCELLED, PAUSED
    
    -- Планирование
    planned_start_date TIMESTAMP WITH TIME ZONE,
    planned_end_date TIMESTAMP WITH TIME ZONE,
    actual_start_date TIMESTAMP WITH TIME ZONE,
    actual_end_date TIMESTAMP WITH TIME ZONE,
    
    -- Метрики (вычисляемые)
    total_cases INTEGER DEFAULT 0,
    passed_count INTEGER DEFAULT 0,
    failed_count INTEGER DEFAULT 0,
    blocked_count INTEGER DEFAULT 0,
    skipped_count INTEGER DEFAULT 0,
    not_run_count INTEGER DEFAULT 0,
    
    -- Окружение
    environment VARCHAR(100), -- DEV, TEST, STAGE, PROD
    browser VARCHAR(100), -- Chrome, Firefox, Safari, etc.
    os VARCHAR(100), -- Windows, macOS, Linux, Android, iOS
    version VARCHAR(100), -- версия тестируемого приложения
    configuration JSONB, -- дополнительные настройки окружения
    
    -- Связи
    jira_sprint_id VARCHAR(50), -- связь со спринтом Jira
    build_number VARCHAR(100), -- номер сборки
    branch VARCHAR(255), -- ветка в Git
    
    -- Аудит
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_by VARCHAR(255),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    
    -- Завершение
    completed_by VARCHAR(255),
    completed_at TIMESTAMP WITH TIME ZONE,
    completion_notes TEXT
);

CREATE INDEX IF NOT EXISTS idx_test_runs_project ON test_runs(project_id);
CREATE INDEX IF NOT EXISTS idx_test_runs_suite ON test_runs(suite_id);
CREATE INDEX IF NOT EXISTS idx_test_runs_status ON test_runs(status);
CREATE INDEX IF NOT EXISTS idx_test_runs_type ON test_runs(type);
CREATE INDEX IF NOT EXISTS idx_test_runs_dates ON test_runs(planned_start_date, planned_end_date);
CREATE INDEX IF NOT EXISTS idx_test_runs_environment ON test_runs(environment);

-- -----------------------------------------------------
-- Результаты выполнения тест-кейсов
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS test_run_results
(
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    test_run_id UUID NOT NULL REFERENCES test_runs(id) ON DELETE CASCADE,
    test_case_id UUID NOT NULL REFERENCES test_cases(id) ON DELETE CASCADE,
    suite_item_id UUID REFERENCES test_suite_items(id) ON DELETE SET NULL,
    
    -- Статус выполнения
    status VARCHAR(50) NOT NULL DEFAULT 'NOT_RUN', -- PASSED, FAILED, BLOCKED, SKIPPED, NOT_RUN
    
    -- Результаты
    actual_result TEXT, -- что произошло на самом деле
    comments TEXT, -- комментарии тестировщика
    defects TEXT[], -- список связанных дефектов (Jira keys)
    
    -- Время
    started_at TIMESTAMP WITH TIME ZONE,
    completed_at TIMESTAMP WITH TIME ZONE,
    duration_seconds INTEGER, -- длительность выполнения
    
    -- Данные выполнения
    steps_results JSONB, -- результаты по шагам: [{"step": 1, "status": "PASSED", "comment": "..."}]
    attachments TEXT[], -- ссылки на вложения (скриншоты, логи)
    test_data_used JSONB, -- использованные тестовые данные
    
    -- Исполнитель
    executed_by VARCHAR(255),
    executed_at TIMESTAMP WITH TIME ZONE,
    
    -- Для автоматизированных тестов
    automated_log TEXT, -- лог автотеста
    stack_trace TEXT, -- стек-трейс при падении
    
    -- Аудит
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    
    UNIQUE(test_run_id, test_case_id)
);

CREATE INDEX IF NOT EXISTS idx_test_run_results_run ON test_run_results(test_run_id);
CREATE INDEX IF NOT EXISTS idx_test_run_results_case ON test_run_results(test_case_id);
CREATE INDEX IF NOT EXISTS idx_test_run_results_status ON test_run_results(status);
CREATE INDEX IF NOT EXISTS idx_test_run_results_executed ON test_run_results(executed_by);

-- -----------------------------------------------------
-- История статусов прогона
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS test_run_status_history
(
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    test_run_id UUID NOT NULL REFERENCES test_runs(id) ON DELETE CASCADE,
    
    old_status VARCHAR(50),
    new_status VARCHAR(50) NOT NULL,
    changed_by VARCHAR(255) NOT NULL,
    changed_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    reason TEXT
);

CREATE INDEX IF NOT EXISTS idx_test_run_status_history_run ON test_run_status_history(test_run_id);

-- -----------------------------------------------------
-- Триггеры
-- -----------------------------------------------------
CREATE TRIGGER update_test_runs_updated_at
    BEFORE UPDATE ON test_runs
    FOR EACH ROW
    EXECUTE FUNCTION update_updated_at_column();

CREATE TRIGGER update_test_run_results_updated_at
    BEFORE UPDATE ON test_run_results
    FOR EACH ROW
    EXECUTE FUNCTION update_updated_at_column();

-- -----------------------------------------------------
-- Функция для обновления метрик прогона
-- -----------------------------------------------------
CREATE OR REPLACE FUNCTION update_run_metrics()
RETURNS TRIGGER AS $$
BEGIN
    IF TG_OP = 'INSERT' THEN
        UPDATE test_runs SET 
            total_cases = total_cases + 1,
            not_run_count = not_run_count + 1
        WHERE id = NEW.test_run_id;
        RETURN NEW;
    ELSIF TG_OP = 'UPDATE' THEN
        -- Уменьшаем старый статус
        IF OLD.status = 'PASSED' THEN
            UPDATE test_runs SET passed_count = GREATEST(passed_count - 1, 0) WHERE id = NEW.test_run_id;
        ELSIF OLD.status = 'FAILED' THEN
            UPDATE test_runs SET failed_count = GREATEST(failed_count - 1, 0) WHERE id = NEW.test_run_id;
        ELSIF OLD.status = 'BLOCKED' THEN
            UPDATE test_runs SET blocked_count = GREATEST(blocked_count - 1, 0) WHERE id = NEW.test_run_id;
        ELSIF OLD.status = 'SKIPPED' THEN
            UPDATE test_runs SET skipped_count = GREATEST(skipped_count - 1, 0) WHERE id = NEW.test_run_id;
        ELSIF OLD.status = 'NOT_RUN' THEN
            UPDATE test_runs SET not_run_count = GREATEST(not_run_count - 1, 0) WHERE id = NEW.test_run_id;
        END IF;
        
        -- Увеличиваем новый статус
        IF NEW.status = 'PASSED' THEN
            UPDATE test_runs SET passed_count = passed_count + 1 WHERE id = NEW.test_run_id;
        ELSIF NEW.status = 'FAILED' THEN
            UPDATE test_runs SET failed_count = failed_count + 1 WHERE id = NEW.test_run_id;
        ELSIF NEW.status = 'BLOCKED' THEN
            UPDATE test_runs SET blocked_count = blocked_count + 1 WHERE id = NEW.test_run_id;
        ELSIF NEW.status = 'SKIPPED' THEN
            UPDATE test_runs SET skipped_count = skipped_count + 1 WHERE id = NEW.test_run_id;
        ELSIF NEW.status = 'NOT_RUN' THEN
            UPDATE test_runs SET not_run_count = not_run_count + 1 WHERE id = NEW.test_run_id;
        END IF;
        
        RETURN NEW;
    ELSIF TG_OP = 'DELETE' THEN
        UPDATE test_runs SET total_cases = GREATEST(total_cases - 1, 0) WHERE id = OLD.test_run_id;
        IF OLD.status = 'PASSED' THEN
            UPDATE test_runs SET passed_count = GREATEST(passed_count - 1, 0) WHERE id = OLD.test_run_id;
        ELSIF OLD.status = 'FAILED' THEN
            UPDATE test_runs SET failed_count = GREATEST(failed_count - 1, 0) WHERE id = OLD.test_run_id;
        ELSIF OLD.status = 'BLOCKED' THEN
            UPDATE test_runs SET blocked_count = GREATEST(blocked_count - 1, 0) WHERE id = OLD.test_run_id;
        ELSIF OLD.status = 'SKIPPED' THEN
            UPDATE test_runs SET skipped_count = GREATEST(skipped_count - 1, 0) WHERE id = OLD.test_run_id;
        ELSIF OLD.status = 'NOT_RUN' THEN
            UPDATE test_runs SET not_run_count = GREATEST(not_run_count - 1, 0) WHERE id = OLD.test_run_id;
        END IF;
        RETURN OLD;
    END IF;
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER update_run_metrics_on_result_change
    AFTER INSERT OR UPDATE OR DELETE ON test_run_results
    FOR EACH ROW
    EXECUTE FUNCTION update_run_metrics();

-- -----------------------------------------------------
-- Представления
-- -----------------------------------------------------
CREATE OR REPLACE VIEW test_runs_with_progress AS
SELECT 
    tr.*,
    p.name as project_name,
    ts.name as suite_name,
    CASE 
        WHEN tr.total_cases = 0 THEN 0
        ELSE ROUND((tr.passed_count::numeric / tr.total_cases) * 100, 2)
    END as pass_rate,
    CASE 
        WHEN tr.total_cases = 0 THEN 0
        ELSE ROUND(((tr.passed_count + tr.failed_count + tr.blocked_count + tr.skipped_count)::numeric / tr.total_cases) * 100, 2)
    END as progress_rate,
    tr.passed_count + tr.failed_count + tr.blocked_count + tr.skipped_count as executed_count
FROM test_runs tr
JOIN test_case_projects p ON tr.project_id = p.id
LEFT JOIN test_suites ts ON tr.suite_id = ts.id;

CREATE OR REPLACE VIEW test_run_results_detail AS
SELECT 
    trr.*,
    tc.title as test_case_title,
    tc.type as test_case_type,
    tc.priority as test_case_priority,
    tr.name as run_name,
    tr.status as run_status,
    p.name as project_name
FROM test_run_results trr
JOIN test_cases tc ON trr.test_case_id = tc.id
JOIN test_runs tr ON trr.test_run_id = tr.id
JOIN test_case_projects p ON tr.project_id = p.id;