-- =====================================================
-- Исправление триггера update_project_analytics
-- Проблема: при удалении проекта CASCADE удаляет test_cases,
-- триггер срабатывает и пытается обновить test_case_project_analytics,
-- которая уже удаляется каскадно, что вызывает ошибку FK constraint
-- =====================================================

-- Удаляем старый триггер
DROP TRIGGER IF EXISTS update_project_analytics_after_test_case ON test_cases;

-- Удаляем старую функцию
DROP FUNCTION IF EXISTS update_project_analytics();

-- Создаём исправленную функцию, которая проверяет существование проекта
CREATE OR REPLACE FUNCTION update_project_analytics()
RETURNS TRIGGER AS $$
DECLARE
    v_project_id UUID;
BEGIN
    -- Определяем project_id в зависимости от операции
    IF TG_OP = 'DELETE' THEN
        v_project_id := OLD.project_id;
    ELSE
        v_project_id := NEW.project_id;
    END IF;
    
    -- Проверяем, существует ли проект (если нет - не делаем ничего)
    -- Это предотвращает ошибку при каскадном удалении проекта
    IF NOT EXISTS (SELECT 1 FROM test_case_projects WHERE id = v_project_id) THEN
        RETURN NULL;
    END IF;
    
    -- Обновляем или вставляем аналитику
    INSERT INTO test_case_project_analytics (project_id, total_test_cases, active_test_cases, draft_test_cases)
    SELECT 
        v_project_id,
        COUNT(*),
        COUNT(*) FILTER (WHERE status = 'ACTIVE'),
        COUNT(*) FILTER (WHERE status = 'DRAFT')
    FROM test_cases 
    WHERE project_id = v_project_id
    ON CONFLICT (project_id) DO UPDATE SET
        total_test_cases = EXCLUDED.total_test_cases,
        active_test_cases = EXCLUDED.active_test_cases,
        draft_test_cases = EXCLUDED.draft_test_cases,
        last_calculated_at = NOW();
    
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;

-- Восстанавливаем триггер
CREATE TRIGGER update_project_analytics_after_test_case
AFTER INSERT OR UPDATE OR DELETE ON test_cases
FOR EACH ROW EXECUTE FUNCTION update_project_analytics();