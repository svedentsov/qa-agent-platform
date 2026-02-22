-- V83: Create Test Plans tables (Zephyr Scale model)
-- Test Plans replace Test Suites as the main organization unit
-- Test Runs are linked to Test Plans instead of Test Suites

-- =====================================================
-- Test Plans table
-- =====================================================
CREATE TABLE IF NOT EXISTS test_plans
(
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE CASCADE,
    parent_plan_id UUID REFERENCES test_plans(id) ON DELETE SET NULL,
    
    name VARCHAR(255) NOT NULL,
    description TEXT,
    
    type VARCHAR(50) NOT NULL DEFAULT 'FUNCTIONAL',
    status VARCHAR(50) NOT NULL DEFAULT 'DRAFT',
    priority INTEGER NOT NULL DEFAULT 0,
    
    estimated_duration_minutes INTEGER,
    tags TEXT[],
    
    test_case_count INTEGER NOT NULL DEFAULT 0,
    last_run_at TIMESTAMP WITH TIME ZONE,
    last_run_status VARCHAR(50),
    
    created_by VARCHAR(255),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_by VARCHAR(255),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

-- Indexes
CREATE INDEX IF NOT EXISTS idx_test_plans_project ON test_plans(project_id);
CREATE INDEX IF NOT EXISTS idx_test_plans_parent ON test_plans(parent_plan_id);
CREATE INDEX IF NOT EXISTS idx_test_plans_status ON test_plans(status);
CREATE INDEX IF NOT EXISTS idx_test_plans_type ON test_plans(type);

-- =====================================================
-- Test Plan Items table (links test plans to test cases)
-- =====================================================
CREATE TABLE IF NOT EXISTS test_plan_items
(
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    plan_id UUID NOT NULL REFERENCES test_plans(id) ON DELETE CASCADE,
    test_case_id UUID NOT NULL REFERENCES test_cases(id) ON DELETE CASCADE,
    
    sort_order INTEGER NOT NULL DEFAULT 0,
    is_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    
    custom_priority VARCHAR(20),
    custom_test_data JSONB,
    notes TEXT,
    
    added_by VARCHAR(255),
    added_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

-- Indexes
CREATE INDEX IF NOT EXISTS idx_test_plan_items_plan ON test_plan_items(plan_id);
CREATE INDEX IF NOT EXISTS idx_test_plan_items_test_case ON test_plan_items(test_case_id);
CREATE INDEX IF NOT EXISTS idx_test_plan_items_order ON test_plan_items(plan_id, sort_order);

-- =====================================================
-- Update test_runs to link to test_plans instead of test_suites
-- =====================================================
-- First, add plan_id column (nullable for backward compatibility)
ALTER TABLE test_runs 
ADD COLUMN IF NOT EXISTS plan_id UUID REFERENCES test_plans(id) ON DELETE SET NULL;

-- Update existing runs that have suite_id to link to a plan (optional - can be done manually)
-- For now, we keep suite_id for backward compatibility

-- Update indexes
CREATE INDEX IF NOT EXISTS idx_test_runs_plan ON test_runs(plan_id);

-- =====================================================
-- Triggers for automatic timestamp updates
-- =====================================================
CREATE OR REPLACE FUNCTION update_test_plans_updated_at()
RETURNS TRIGGER AS $$
BEGIN
    NEW.updated_at = NOW();
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER update_test_plans_updated_at
    BEFORE UPDATE ON test_plans
    FOR EACH ROW
    EXECUTE FUNCTION update_test_plans_updated_at();

-- =====================================================
-- Trigger to update test_case_count on item changes
-- =====================================================
CREATE OR REPLACE FUNCTION update_plan_count_on_item_change()
RETURNS TRIGGER AS $$
BEGIN
    IF TG_OP = 'INSERT' THEN
        UPDATE test_plans SET test_case_count = test_case_count + 1 WHERE id = NEW.plan_id;
        RETURN NEW;
    ELSIF TG_OP = 'DELETE' THEN
        UPDATE test_plans SET test_case_count = GREATEST(test_case_count - 1, 0) WHERE id = OLD.plan_id;
        RETURN OLD;
    END IF;
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER update_plan_count_on_item_change
    AFTER INSERT OR DELETE ON test_plan_items
    FOR EACH ROW
    EXECUTE FUNCTION update_plan_count_on_item_change();

-- =====================================================
-- Views for Test Plans with stats
-- =====================================================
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
    tp.tags,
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

-- =====================================================
-- View for Test Runs with Plan info
-- =====================================================
CREATE OR REPLACE VIEW test_runs_with_plan AS
SELECT
    tr.id,
    tr.project_id,
    tr.plan_id,
    tr.suite_id,  -- Kept for backward compatibility
    tr.name,
    tr.description,
    tr.type,
    tr.status,
    tr.planned_start_date,
    tr.planned_end_date,
    tr.actual_start_date,
    tr.actual_end_date,
    tr.total_cases,
    tr.passed_count,
    tr.failed_count,
    tr.blocked_count,
    tr.skipped_count,
    tr.not_run_count,
    tr.environment,
    tr.browser,
    tr.os,
    tr.version,
    tr.jira_sprint_id,
    tr.build_number,
    tr.branch,
    tr.created_by,
    tr.created_at,
    tr.updated_by,
    tr.updated_at,
    tr.completed_by,
    tr.completed_at,
    tr.completion_notes,
    tp.name as plan_name,
    ts.name as suite_name
FROM test_runs tr
LEFT JOIN test_plans tp ON tr.plan_id = tp.id
LEFT JOIN test_suites ts ON tr.suite_id = ts.id;

-- =====================================================
-- Comments
-- =====================================================
COMMENT ON TABLE test_plans IS 'План тестирования - группировка тест-кейсов для планирования тестирования (аналог Test Cycle в Zephyr Scale)';
COMMENT ON TABLE test_plan_items IS 'Элемент плана тестирования - связь между планом и тест-кейсом';
COMMENT ON COLUMN test_runs.plan_id IS 'Ссылка на план тестирования (вместо устаревшего suite_id)';
