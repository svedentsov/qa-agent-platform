-- =====================================================
-- Расширение функционала совместной работы агентов и тест-кейсов
-- V78: Agent-TestCase Collaboration Hub
-- =====================================================

-- -----------------------------------------------------
-- Таблица связей агентов с тест-кейсами
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS agent_testcase_mapping
(
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    agent_name VARCHAR(255) NOT NULL,
    test_case_id UUID NOT NULL REFERENCES test_cases(id) ON DELETE CASCADE,
    project_id UUID REFERENCES test_case_projects(id) ON DELETE CASCADE,
    role VARCHAR(100) NOT NULL DEFAULT 'CONTRIBUTOR',
    -- Роли: OWNER, CONTRIBUTOR, REVIEWER, OBSERVER, DELEGATE
    assigned_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    assigned_by VARCHAR(255),
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    auto_assigned BOOLEAN NOT NULL DEFAULT FALSE,
    assignment_criteria JSONB,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    UNIQUE (agent_name, test_case_id)
);

CREATE INDEX IF NOT EXISTS idx_agent_tc_mapping_agent ON agent_testcase_mapping (agent_name);
CREATE INDEX IF NOT EXISTS idx_agent_tc_mapping_case ON agent_testcase_mapping (test_case_id);
CREATE INDEX IF NOT EXISTS idx_agent_tc_mapping_project ON agent_testcase_mapping (project_id);
CREATE INDEX IF NOT EXISTS idx_agent_tc_mapping_role ON agent_testcase_mapping (role);
CREATE INDEX IF NOT EXISTS idx_agent_tc_mapping_active ON agent_testcase_mapping (is_active);

-- -----------------------------------------------------
-- Таблица делегирования между агентами
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS agent_delegation
(
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    delegator_agent VARCHAR(255) NOT NULL,
    delegate_agent VARCHAR(255) NOT NULL,
    test_case_id UUID REFERENCES test_cases(id) ON DELETE CASCADE,
    project_id UUID REFERENCES test_case_projects(id) ON DELETE CASCADE,
    task_type VARCHAR(100) NOT NULL,
    task_description TEXT,
    status VARCHAR(50) NOT NULL DEFAULT 'PENDING',
    -- PENDING, ACCEPTED, REJECTED, COMPLETED, CANCELLED
    priority INTEGER DEFAULT 0,
    due_at TIMESTAMP WITH TIME ZONE,
    context JSONB,
    result JSONB,
    delegation_reason TEXT,
    rejection_reason TEXT,
    completed_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agent_delegation_delegator ON agent_delegation (delegator_agent);
CREATE INDEX IF NOT EXISTS idx_agent_delegation_delegate ON agent_delegation (delegate_agent);
CREATE INDEX IF NOT EXISTS idx_agent_delegation_case ON agent_delegation (test_case_id);
CREATE INDEX IF NOT EXISTS idx_agent_delegation_status ON agent_delegation (status);

-- -----------------------------------------------------
-- Timeline событий совместной работы
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS collaboration_timeline
(
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    test_case_id UUID NOT NULL REFERENCES test_cases(id) ON DELETE CASCADE,
    project_id UUID REFERENCES test_case_projects(id) ON DELETE CASCADE,
    agent_name VARCHAR(255) NOT NULL,
    event_type VARCHAR(100) NOT NULL,
    -- CREATED, UPDATED, REVIEWED, APPROVED, REJECTED, COMMENTED, 
    -- DELEGATED, COMPLETED, BLOCKED, UNBLOCKED, MENTIONED
    event_data JSONB,
    previous_value JSONB,
    new_value JSONB,
    description TEXT,
    related_agent VARCHAR(255),
    is_ai_generated BOOLEAN DEFAULT FALSE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_collaboration_timeline_case ON collaboration_timeline (test_case_id);
CREATE INDEX IF NOT EXISTS idx_collaboration_timeline_agent ON collaboration_timeline (agent_name);
CREATE INDEX IF NOT EXISTS idx_collaboration_timeline_type ON collaboration_timeline (event_type);
CREATE INDEX IF NOT EXISTS idx_collaboration_timeline_project ON collaboration_timeline (project_id);
CREATE INDEX IF NOT EXISTS idx_collaboration_timeline_created ON collaboration_timeline (created_at DESC);

-- -----------------------------------------------------
-- Approval workflow между агентами
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS agent_approval_workflow
(
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    test_case_id UUID REFERENCES test_cases(id) ON DELETE CASCADE,
    draft_id UUID,
    project_id UUID REFERENCES test_case_projects(id) ON DELETE CASCADE,
    workflow_type VARCHAR(100) NOT NULL,
    -- GENERATION, REVIEW, EDITION, DETAILING, APPROVAL
    requesting_agent VARCHAR(255) NOT NULL,
    approving_agent VARCHAR(255),
    approval_type VARCHAR(50) NOT NULL,
    -- AUTO, MANUAL, DELEGATED
    status VARCHAR(50) NOT NULL DEFAULT 'PENDING',
    -- PENDING, IN_REVIEW, APPROVED, REJECTED, CANCELLED
    priority INTEGER DEFAULT 0,
    context JSONB,
    approval_notes TEXT,
    rejection_reason TEXT,
    due_at TIMESTAMP WITH TIME ZONE,
    approved_at TIMESTAMP WITH TIME ZONE,
    rejected_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agent_approval_case ON agent_approval_workflow (test_case_id);
CREATE INDEX IF NOT EXISTS idx_agent_approval_draft ON agent_approval_workflow (draft_id);
CREATE INDEX IF NOT EXISTS idx_agent_approval_requesting ON agent_approval_workflow (requesting_agent);
CREATE INDEX IF NOT EXISTS idx_agent_approval_approving ON agent_approval_workflow (approving_agent);
CREATE INDEX IF NOT EXISTS idx_agent_approval_status ON agent_approval_workflow (status);
CREATE INDEX IF NOT EXISTS idx_agent_approval_project ON agent_approval_workflow (project_id);

-- -----------------------------------------------------
-- Метрики производительности агентов по тест-кейсам
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS agent_performance_metrics
(
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    agent_name VARCHAR(255) NOT NULL,
    project_id UUID REFERENCES test_case_projects(id) ON DELETE CASCADE,
    test_case_id UUID REFERENCES test_cases(id) ON DELETE CASCADE,
    total_tasks INTEGER NOT NULL DEFAULT 0,
    completed_tasks INTEGER NOT NULL DEFAULT 0,
    failed_tasks INTEGER NOT NULL DEFAULT 0,
    avg_completion_time_seconds FLOAT,
    quality_score FLOAT,
    collaboration_score FLOAT,
    last_task_at TIMESTAMP WITH TIME ZONE,
    calculated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    UNIQUE (agent_name, test_case_id)
);

CREATE INDEX IF NOT EXISTS idx_agent_perf_agent ON agent_performance_metrics (agent_name);
CREATE INDEX IF NOT EXISTS idx_agent_perf_case ON agent_performance_metrics (test_case_id);
CREATE INDEX IF NOT EXISTS idx_agent_perf_project ON agent_performance_metrics (project_id);
CREATE INDEX IF NOT EXISTS idx_agent_perf_quality ON agent_performance_metrics (quality_score DESC);

-- -----------------------------------------------------
-- История выполнения агентов для тест-кейсов
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS agent_testcase_execution_history
(
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    execution_id UUID NOT NULL,
    agent_name VARCHAR(255) NOT NULL,
    test_case_id UUID REFERENCES test_cases(id) ON DELETE CASCADE,
    project_id UUID REFERENCES test_case_projects(id) ON DELETE CASCADE,
    action_type VARCHAR(100) NOT NULL,
    -- GENERATION, REVIEW, EDIT, ANALYSIS, OPTIMIZATION
    status VARCHAR(50) NOT NULL,
    -- STARTED, IN_PROGRESS, COMPLETED, FAILED, CANCELLED
    input_data JSONB,
    output_data JSONB,
    error_message TEXT,
    duration_ms INTEGER,
    triggered_by VARCHAR(255),
    parent_execution_id UUID,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agent_tc_exec_history_exec ON agent_testcase_execution_history (execution_id);
CREATE INDEX IF NOT EXISTS idx_agent_tc_exec_history_agent ON agent_testcase_execution_history (agent_name);
CREATE INDEX IF NOT EXISTS idx_agent_tc_exec_history_case ON agent_testcase_execution_history (test_case_id);
CREATE INDEX IF NOT EXISTS idx_agent_tc_exec_history_project ON agent_testcase_execution_history (project_id);
CREATE INDEX IF NOT EXISTS idx_agent_tc_exec_history_created ON agent_testcase_execution_history (created_at DESC);

-- -----------------------------------------------------
-- Связи между тест-кейсами для регрессии
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS test_case_pairs
(
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    primary_test_case_id UUID NOT NULL REFERENCES test_cases(id) ON DELETE CASCADE,
    paired_test_case_id UUID NOT NULL REFERENCES test_cases(id) ON DELETE CASCADE,
    project_id UUID REFERENCES test_case_projects(id) ON DELETE CASCADE,
    pair_type VARCHAR(50) NOT NULL,
    -- REGRESSION, DEPENDENCY, SIMILAR, COMPLEMENTARY
    similarity_score FLOAT,
    reason TEXT,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by_agent VARCHAR(255),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    UNIQUE (primary_test_case_id, paired_test_case_id)
);

CREATE INDEX IF NOT EXISTS idx_test_case_pairs_primary ON test_case_pairs (primary_test_case_id);
CREATE INDEX IF NOT EXISTS idx_test_case_pairs_paired ON test_case_pairs (paired_test_case_id);
CREATE INDEX IF NOT EXISTS idx_test_case_pairs_project ON test_case_pairs (project_id);
CREATE INDEX IF NOT EXISTS idx_test_case_pairs_type ON test_case_pairs (pair_type);

-- -----------------------------------------------------
-- Рекомендации тест-кейсов
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS test_case_recommendations
(
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    source_test_case_id UUID NOT NULL REFERENCES test_cases(id) ON DELETE CASCADE,
    recommended_test_case_id UUID NOT NULL REFERENCES test_cases(id) ON DELETE CASCADE,
    project_id UUID REFERENCES test_case_projects(id) ON DELETE CASCADE,
    recommendation_type VARCHAR(50) NOT NULL,
    -- SIMILAR, RELATED, BLOCKING, DEPENDENT, ALTERNATIVE
    confidence_score FLOAT,
    reason TEXT,
    generated_by_agent VARCHAR(255),
    is_relevant BOOLEAN,
    feedback_note TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    UNIQUE (source_test_case_id, recommended_test_case_id, recommendation_type)
);

CREATE INDEX IF NOT EXISTS idx_tc_recommendations_source ON test_case_recommendations (source_test_case_id);
CREATE INDEX IF NOT EXISTS idx_tc_recommendations_recommended ON test_case_recommendations (recommended_test_case_id);
CREATE INDEX IF NOT EXISTS idx_tc_recommendations_project ON test_case_recommendations (project_id);
CREATE INDEX IF NOT EXISTS idx_tc_recommendations_type ON test_case_recommendations (recommendation_type);

-- -----------------------------------------------------
-- Наблюдатели за изменениями тест-кейсов
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS test_case_observers
(
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    test_case_id UUID NOT NULL REFERENCES test_cases(id) ON DELETE CASCADE,
    project_id UUID REFERENCES test_case_projects(id) ON DELETE CASCADE,
    observer_type VARCHAR(50) NOT NULL,
    -- AGENT, USER, SYSTEM
    observer_identifier VARCHAR(255) NOT NULL,
    watch_events JSONB NOT NULL DEFAULT '["CREATED", "UPDATED", "DELETED", "STATUS_CHANGED"]',
    notification_channel VARCHAR(50),
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    last_notified_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    UNIQUE (test_case_id, observer_type, observer_identifier)
);

CREATE INDEX IF NOT EXISTS idx_tc_observers_case ON test_case_observers (test_case_id);
CREATE INDEX IF NOT EXISTS idx_tc_observers_identifier ON test_case_observers (observer_identifier);
CREATE INDEX IF NOT EXISTS idx_tc_observers_project ON test_case_observers (project_id);
CREATE INDEX IF NOT EXISTS idx_tc_observers_active ON test_case_observers (is_active);

-- -----------------------------------------------------
-- Уведомления для агентов
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS agent_notifications
(
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    agent_name VARCHAR(255) NOT NULL,
    test_case_id UUID REFERENCES test_cases(id) ON DELETE CASCADE,
    project_id UUID REFERENCES test_case_projects(id) ON DELETE CASCADE,
    notification_type VARCHAR(100) NOT NULL,
    -- TASK_ASSIGNED, TASK_COMPLETED, APPROVAL_REQUIRED, 
    -- BLOCKED, MENTIONED, DELEGATED, STATUS_CHANGED
    title VARCHAR(255) NOT NULL,
    message TEXT,
    priority VARCHAR(20) NOT NULL DEFAULT 'NORMAL',
    -- LOW, NORMAL, HIGH, URGENT
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    -- PENDING, SENT, READ, ACKNOWLEDGED, DISMISSED
    context JSONB,
    action_url VARCHAR(512),
    sent_at TIMESTAMP WITH TIME ZONE,
    read_at TIMESTAMP WITH TIME ZONE,
    acknowledged_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agent_notif_agent ON agent_notifications (agent_name);
CREATE INDEX IF NOT EXISTS idx_agent_notif_case ON agent_notifications (test_case_id);
CREATE INDEX IF NOT EXISTS idx_agent_notif_project ON agent_notifications (project_id);
CREATE INDEX IF NOT EXISTS idx_agent_notif_status ON agent_notifications (status);
CREATE INDEX IF NOT EXISTS idx_agent_notif_type ON agent_notifications (notification_type);
CREATE INDEX IF NOT EXISTS idx_agent_notif_created ON agent_notifications (created_at DESC);

-- -----------------------------------------------------
-- Представления для аналитики
-- -----------------------------------------------------

-- Агент-тест-кейс матрица покрытия
CREATE OR REPLACE VIEW agent_coverage_matrix AS
SELECT 
    atm.agent_name,
    atm.project_id,
    p.name as project_name,
    COUNT(DISTINCT atm.test_case_id) as assigned_count,
    COUNT(DISTINCT CASE WHEN tc.status = 'ACTIVE' THEN atm.test_case_id END) as active_count,
    COUNT(DISTINCT CASE WHEN tc.automated = true THEN atm.test_case_id END) as automated_count,
    COUNT(DISTINCT CASE WHEN tc.status = 'APPROVED' THEN atm.test_case_id END) as approved_count
FROM agent_testcase_mapping atm
JOIN test_case_projects p ON atm.project_id = p.id
LEFT JOIN test_cases tc ON atm.test_case_id = tc.id
WHERE atm.is_active = true
GROUP BY atm.agent_name, atm.project_id, p.name;

-- Активные делегации
CREATE OR REPLACE VIEW active_delegations_view AS
SELECT 
    ad.*,
    tc.title as test_case_title,
    p.name as project_name
FROM agent_delegation ad
LEFT JOIN test_cases tc ON ad.test_case_id = tc.id
LEFT JOIN test_case_projects p ON ad.project_id = p.id
WHERE ad.status IN ('PENDING', 'ACCEPTED', 'IN_PROGRESS');

-- Просмотр ожидающих approval
CREATE OR REPLACE VIEW pending_agent_approvals AS
SELECT 
    aaw.*,
    tc.title as test_case_title,
    p.name as project_name
FROM agent_approval_workflow aaw
LEFT JOIN test_cases tc ON aaw.test_case_id = tc.id
LEFT JOIN test_case_projects p ON aaw.project_id = p.id
WHERE aaw.status = 'PENDING';

-- -----------------------------------------------------
-- Триггеры для автоматического обновления
-- -----------------------------------------------------

-- Триггер для обновления updated_at
CREATE OR REPLACE FUNCTION update_timestamp()
RETURNS TRIGGER AS $$
BEGIN
    NEW.updated_at = NOW();
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

-- Применяем к таблицам с updated_at
CREATE TRIGGER update_agent_tc_mapping_timestamp
    BEFORE UPDATE ON agent_testcase_mapping
    FOR EACH ROW EXECUTE FUNCTION update_timestamp();

CREATE TRIGGER update_agent_delegation_timestamp
    BEFORE UPDATE ON agent_delegation
    FOR EACH ROW EXECUTE FUNCTION update_timestamp();

CREATE TRIGGER update_agent_approval_timestamp
    BEFORE UPDATE ON agent_approval_workflow
    FOR EACH ROW EXECUTE FUNCTION update_timestamp();

-- Триггер для создания записи в timeline при изменении тест-кейса
CREATE OR REPLACE FUNCTION log_testcase_change()
RETURNS TRIGGER AS $$
BEGIN
    INSERT INTO collaboration_timeline (test_case_id, project_id, agent_name, event_type, previous_value, new_value, description)
    VALUES (
        NEW.id,
        NEW.project_id,
        'SYSTEM',
        CASE 
            WHEN TG_OP = 'INSERT' THEN 'CREATED'
            WHEN TG_OP = 'UPDATE' THEN 'UPDATED'
        END,
        CASE WHEN TG_OP = 'UPDATE' THEN to_jsonb(OLD) END,
        to_jsonb(NEW),
        CASE 
            WHEN TG_OP = 'INSERT' THEN 'Test case created'
            WHEN TG_OP = 'UPDATE' THEN 'Test case updated'
        END
    );
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER testcase_change_logger
    AFTER INSERT OR UPDATE ON test_cases
    FOR EACH ROW EXECUTE FUNCTION log_testcase_change();

-- Триггер для обновления метрик агента
CREATE OR REPLACE FUNCTION update_agent_performance()
RETURNS TRIGGER AS $$
DECLARE
    v_metrics agent_performance_metrics%ROWTYPE;
BEGIN
    SELECT * INTO v_metrics 
    FROM agent_performance_metrics 
    WHERE agent_name = NEW.agent_name AND test_case_id = NEW.test_case_id;
    
    IF FOUND THEN
        UPDATE agent_performance_metrics 
        SET total_tasks = total_tasks + 1,
            completed_tasks = completed_tasks + CASE WHEN NEW.status = 'COMPLETED' THEN 1 ELSE 0 END,
            failed_tasks = failed_tasks + CASE WHEN NEW.status = 'FAILED' THEN 1 ELSE 0 END,
            last_task_at = NEW.created_at,
            calculated_at = NOW()
        WHERE agent_name = NEW.agent_name AND test_case_id = NEW.test_case_id;
    ELSE
        INSERT INTO agent_performance_metrics (agent_name, test_case_id, project_id, total_tasks, completed_tasks, failed_tasks, last_task_at)
        VALUES (NEW.agent_name, NEW.test_case_id, NEW.project_id, 1, 
                CASE WHEN NEW.status = 'COMPLETED' THEN 1 ELSE 0 END,
                CASE WHEN NEW.status = 'FAILED' THEN 1 ELSE 0 END,
                NEW.created_at);
    END IF;
    
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER agent_performance_updater
    AFTER INSERT ON agent_testcase_execution_history
    FOR EACH ROW EXECUTE FUNCTION update_agent_performance();
