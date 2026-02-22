-- V87: Remove tags from test cases and related tables
-- Tags functionality has been removed from the test case management system

-- 1. Drop views that depend on tags column
DROP VIEW IF EXISTS test_cases_with_project;
DROP VIEW IF EXISTS test_case_version_history;

-- 2. Remove tags column from test_cases
ALTER TABLE test_cases DROP COLUMN IF EXISTS tags;

-- 3. Recreate view without tags column
CREATE OR REPLACE VIEW test_cases_with_project AS
SELECT tc.*,
       p.name   as project_name,
       p.status as project_status,
       ts.title as source_title,
       ts.source_type
FROM test_cases tc
         JOIN test_case_projects p ON tc.project_id = p.id
         LEFT JOIN test_case_sources ts ON tc.source_id = ts.id;

-- 4. Drop views that depend on tags in test_plans
DROP VIEW IF EXISTS test_plans_with_stats;

-- 5. Remove tags column from test_plans
ALTER TABLE test_plans DROP COLUMN IF EXISTS tags;

-- 6. Remove tags column from test_case_versions
ALTER TABLE test_case_versions DROP COLUMN IF EXISTS tags;

-- 7. Remove tags column from test_case_templates
ALTER TABLE test_case_templates DROP COLUMN IF EXISTS tags;

-- 8. Recreate view without tags
CREATE OR REPLACE VIEW test_plans_with_stats AS
SELECT
    tp.id,
    tp.project_id,
    tp.parent_plan_id,
    tp.name,
    tp.description,
    tp.type,
    tp.status,
    tp.priority,
    tp.estimated_duration_minutes,
    tp.test_case_count,
    tp.last_run_at,
    tp.last_run_status,
    tp.created_by,
    tp.created_at,
    tp.updated_by,
    tp.updated_at,
    pp.name as parent_plan_name,
    (SELECT COUNT(*) FROM test_plan_items WHERE plan_id = tp.id AND is_enabled = TRUE) as enabled_count,
    (SELECT COUNT(*) FROM test_plan_items WHERE plan_id = tp.id AND is_enabled = FALSE) as disabled_count,
    (SELECT COUNT(DISTINCT tr.id) FROM test_runs tr WHERE tr.plan_id = tp.id) as run_count
FROM test_plans tp
LEFT JOIN test_plans pp ON tp.parent_plan_id = pp.id;

-- 9. Recreate test_case_version_history view without tags
CREATE OR REPLACE VIEW test_case_version_history AS
SELECT 
    tcv.id,
    tcv.test_case_id,
    tcv.version_number,
    tcv.title,
    tcv.description,
    tcv.type,
    tcv.priority,
    tcv.status,
    tcv.preconditions,
    tcv.steps,
    tcv.expected_result,
    tcv.test_data,
    tcv.automated,
    tcv.change_type,
    tcv.change_summary,
    tcv.changed_fields,
    tcv.diff,
    tcv.changed_by,
    tcv.changed_at,
    tcv.previous_version_id,
    tc.title as current_title,
    tc.status as current_status,
    pv.version_number as previous_version_number,
    pv.changed_by as previous_changed_by,
    pv.changed_at as previous_changed_at
FROM test_case_versions tcv
JOIN test_cases tc ON tcv.test_case_id = tc.id
LEFT JOIN test_case_versions pv ON tcv.previous_version_id = pv.id
ORDER BY tcv.test_case_id, tcv.version_number DESC;

-- 10. Update create_test_case_version function to remove tags parameter
CREATE OR REPLACE FUNCTION create_test_case_version(
    p_test_case_id UUID,
    p_change_type VARCHAR(50),
    p_change_summary TEXT,
    p_changed_fields TEXT[],
    p_changed_by VARCHAR(255)
) RETURNS UUID AS $$
DECLARE
    v_test_case RECORD;
    v_new_version INTEGER;
    v_previous_version_id UUID;
    v_new_version_id UUID;
BEGIN
    -- Получаем текущие данные тест-кейса
    SELECT * INTO v_test_case FROM test_cases WHERE id = p_test_case_id;
    
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Test case not found: %', p_test_case_id;
    END IF;
    
    -- Определяем номер новой версии
    SELECT COALESCE(MAX(version_number), 0) + 1 INTO v_new_version
    FROM test_case_versions WHERE test_case_id = p_test_case_id;
    
    -- Получаем ID предыдущей версии
    SELECT id INTO v_previous_version_id
    FROM test_case_versions 
    WHERE test_case_id = p_test_case_id AND version_number = v_new_version - 1;
    
    -- Создаем новую версию (без tags)
    INSERT INTO test_case_versions (
        test_case_id, version_number,
        title, description, type, priority, status,
        preconditions, steps, expected_result, test_data, automated,
        change_type, change_summary, changed_fields,
        changed_by, previous_version_id
    ) VALUES (
        p_test_case_id, v_new_version,
        v_test_case.title, v_test_case.description, v_test_case.type, 
        v_test_case.priority, v_test_case.status,
        v_test_case.preconditions, v_test_case.steps, 
        v_test_case.expected_result, v_test_case.test_data, 
        v_test_case.automated,
        p_change_type, p_change_summary, p_changed_fields,
        p_changed_by, v_previous_version_id
    ) RETURNING id INTO v_new_version_id;
    
    RETURN v_new_version_id;
END;
$$ LANGUAGE plpgsql;