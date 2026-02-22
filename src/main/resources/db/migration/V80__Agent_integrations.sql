-- V80: Agent Integrations (Jira, Confluence, CI/CD)
-- Добавляет таблицы для интеграций агентов с внешними системами

-- Таблица конфигураций интеграций
CREATE TABLE IF NOT EXISTS agent_integration_configs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID REFERENCES test_case_projects(id) ON DELETE CASCADE,
    
    -- Integration type
    integration_type VARCHAR(50) NOT NULL, -- 'JIRA', 'CONFLUENCE', 'CICD'
    
    -- Configuration
    config_name VARCHAR(255) NOT NULL,
    base_url VARCHAR(500) NOT NULL,
    api_key_encrypted TEXT,
    username VARCHAR(255),
    auth_token_encrypted TEXT,
    
    -- Settings
    settings JSONB DEFAULT '{}',
    is_active BOOLEAN DEFAULT TRUE,
    
    -- Webhook configs (for CI/CD)
    webhook_url VARCHAR(500),
    webhook_secret_encrypted TEXT,
    
    created_at TIMESTAMP WITH TIME ZONE DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE DEFAULT NOW(),
    
    UNIQUE(project_id, integration_type, config_name)
);

-- Таблица связей тест-кейсов с Jira
CREATE TABLE IF NOT EXISTS test_case_jira_links (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    test_case_id UUID REFERENCES test_cases(id) ON DELETE CASCADE,
    project_id UUID REFERENCES test_case_projects(id) ON DELETE CASCADE,
    
    -- Jira details
    jira_issue_key VARCHAR(50) NOT NULL,
    jira_issue_type VARCHAR(50), -- 'Bug', 'Task', 'Story', etc.
    jira_status VARCHAR(50),
    jira_priority VARCHAR(50),
    jira_url VARCHAR(500),
    
    -- Link type
    link_type VARCHAR(50) NOT NULL, -- 'BLOCKED_BY', 'VALIDATES', 'COVERS', 'DUPLICATES'
    
    -- Sync status
    sync_status VARCHAR(20) DEFAULT 'SYNCED', -- 'SYNCED', 'PENDING', 'ERROR'
    last_sync_at TIMESTAMP WITH TIME ZONE,
    sync_error TEXT,
    
    created_at TIMESTAMP WITH TIME ZONE DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE DEFAULT NOW(),
    
    UNIQUE(test_case_id, jira_issue_key)
);

-- Таблица CI/CD конфигураций для тест-кейсов
CREATE TABLE IF NOT EXISTS test_case_cicd_configs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    test_case_id UUID REFERENCES test_cases(id) ON DELETE CASCADE,
    project_id UUID REFERENCES test_case_projects(id) ON DELETE CASCADE,
    
    -- CI/CD provider
    provider VARCHAR(50) NOT NULL, -- 'GITHUB_ACTIONS', 'GITLAB_CI', 'JENKINS', 'TEAMCITY'
    
    -- Test execution config
    test_command VARCHAR(500),
    test_framework VARCHAR(100), -- 'JUNIT', 'TESTNG', 'PLAYWRIGHT', 'CYPRESS'
    test_tags VARCHAR(255), -- теги для запуска
    
    -- Pipeline config
    pipeline_name VARCHAR(255),
    stage_name VARCHAR(100),
    
    -- Environment
    environment VARCHAR(50), -- 'DEV', 'STAGING', 'PROD'
    
    -- Execution tracking
    last_executed_at TIMESTAMP WITH TIME ZONE,
    last_execution_status VARCHAR(20), -- 'PASSED', 'FAILED', 'SKIPPED'
    last_execution_duration_ms BIGINT,
    
    is_active BOOLEAN DEFAULT TRUE,
    
    created_at TIMESTAMP WITH TIME ZONE DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE DEFAULT NOW()
);

-- Таблица логов запусков тестов
CREATE TABLE IF NOT EXISTS test_execution_logs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    test_case_id UUID REFERENCES test_cases(id) ON DELETE CASCADE,
    project_id UUID REFERENCES test_case_projects(id) ON DELETE CASCADE,
    
    -- Execution details
    execution_id VARCHAR(255) NOT NULL,
    cicd_provider VARCHAR(50),
    pipeline_name VARCHAR(255),
    run_url VARCHAR(500),
    
    -- Timing
    started_at TIMESTAMP WITH TIME ZONE NOT NULL,
    finished_at TIMESTAMP WITH TIME ZONE,
    duration_ms BIGINT,
    
    -- Status
    status VARCHAR(20) NOT NULL, -- 'RUNNING', 'PASSED', 'FAILED', 'SKIPPED', 'ERROR'
    exit_code INTEGER,
    
    -- Results
    total_tests INTEGER,
    passed_tests INTEGER,
    failed_tests INTEGER,
    skipped_tests INTEGER,
    
    -- Error info
    error_message TEXT,
    stack_trace TEXT,
    
    -- Agent who triggered
    triggered_by_agent VARCHAR(255),
    
    created_at TIMESTAMP WITH TIME ZONE DEFAULT NOW()
);

-- Таблица документации в Confluence
CREATE TABLE IF NOT EXISTS test_case_confluence_docs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    test_case_id UUID REFERENCES test_cases(id) ON DELETE CASCADE,
    project_id UUID REFERENCES test_case_projects(id) ON DELETE CASCADE,
    
    -- Confluence details
    confluence_page_id VARCHAR(50),
    confluence_page_title VARCHAR(255),
    confluence_url VARCHAR(500),
    confluence_space_key VARCHAR(50),
    
    -- Content
    content_version INTEGER DEFAULT 1,
    last_published_at TIMESTAMP WITH TIME ZONE,
    
    -- Sync
    sync_status VARCHAR(20) DEFAULT 'SYNCED',
    last_sync_at TIMESTAMP WITH TIME ZONE,
    
    is_active BOOLEAN DEFAULT TRUE,
    
    created_at TIMESTAMP WITH TIME ZONE DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE DEFAULT NOW()
);

-- Таблица для multi-agent editing - блокировки
CREATE TABLE IF NOT EXISTS agent_edit_locks (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    test_case_id UUID REFERENCES test_cases(id) ON DELETE CASCADE,
    
    -- Lock owner
    agent_name VARCHAR(255) NOT NULL,
    lock_type VARCHAR(20) DEFAULT 'EDIT', -- 'EDIT', 'VIEW'
    
    -- Lock details
    lock_token VARCHAR(255) NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    
    -- Lock context
    locked_fields VARCHAR(255)[], -- какие поля редактируются
    lock_reason TEXT,
    
    created_at TIMESTAMP WITH TIME ZONE DEFAULT NOW()
);

-- Таблица для conflict resolution
CREATE TABLE IF NOT EXISTS edit_conflicts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    test_case_id UUID REFERENCES test_cases(id) ON DELETE CASCADE,
    
    -- Conflict info
    conflict_type VARCHAR(50) NOT NULL, -- 'CONCURRENT_EDIT', 'DELETED_WHILE_EDITING', 'MERGE_FAILED'
    
    -- Conflicting changes
    change_agent_1 VARCHAR(255) NOT NULL,
    change_1 JSONB NOT NULL,
    change_1_timestamp TIMESTAMP WITH TIME ZONE NOT NULL,
    
    change_agent_2 VARCHAR(255) NOT NULL,
    change_2 JSONB NOT NULL,
    change_2_timestamp TIMESTAMP WITH TIME ZONE NOT NULL,
    
    -- Resolution
    resolution VARCHAR(20), -- 'AGENT1_WINS', 'AGENT2_WINS', 'MERGED', 'MANUAL'
    resolved_by VARCHAR(255),
    resolved_at TIMESTAMP WITH TIME ZONE,
    resolution_details JSONB,
    
    created_at TIMESTAMP WITH TIME ZONE DEFAULT NOW()
);

-- Индексы
CREATE INDEX idx_integration_configs_project ON agent_integration_configs(project_id, integration_type);
CREATE INDEX idx_jira_links_testcase ON test_case_jira_links(test_case_id, jira_issue_key);
CREATE INDEX idx_cicd_configs_testcase ON test_case_cicd_configs(test_case_id, provider);
CREATE INDEX idx_execution_logs_testcase ON test_execution_logs(test_case_id, status);
CREATE INDEX idx_execution_logs_provider ON test_execution_logs(cicd_provider, execution_id);
CREATE INDEX idx_confluence_docs_testcase ON test_case_confluence_docs(test_case_id);
CREATE INDEX idx_edit_locks_testcase ON agent_edit_locks(test_case_id, expires_at);
CREATE INDEX idx_edit_locks_token ON agent_edit_locks(lock_token);
CREATE INDEX idx_conflicts_testcase ON edit_conflicts(test_case_id, resolution);

-- Триггер для updated_at
CREATE TRIGGER trg_integration_updated
    BEFORE UPDATE ON agent_integration_configs
    FOR EACH ROW EXECUTE FUNCTION update_timestamp();

CREATE TRIGGER trg_jira_links_updated
    BEFORE UPDATE ON test_case_jira_links
    FOR EACH ROW EXECUTE FUNCTION update_timestamp();

CREATE TRIGGER trg_cicd_configs_updated
    BEFORE UPDATE ON test_case_cicd_configs
    FOR EACH ROW EXECUTE FUNCTION update_timestamp();

CREATE TRIGGER trg_confluence_docs_updated
    BEFORE UPDATE ON test_case_confluence_docs
    FOR EACH ROW EXECUTE FUNCTION update_timestamp();

-- Представление для Jira связей
CREATE OR REPLACE VIEW v_test_case_jira_summary AS
SELECT 
    tc.id as test_case_id,
    tc.title as test_case_title,
    COUNT(tjl.id) as linked_issues,
    COUNT(CASE WHEN tjl.link_type = 'BLOCKED_BY' THEN 1 END) as blocked_count,
    COUNT(CASE WHEN tjl.link_type = 'VALIDATES' THEN 1 END) as validates_count,
    COUNT(CASE WHEN tjl.sync_status = 'ERROR' THEN 1 END) as sync_errors
FROM test_cases tc
LEFT JOIN test_case_jira_links tjl ON tc.id = tjl.test_case_id
GROUP BY tc.id, tc.title;

-- Представление для CI/CD статистики
CREATE OR REPLACE VIEW v_test_case_cicd_stats AS
SELECT 
    tc.id as test_case_id,
    tc.title as test_case_title,
    COUNT(tex.id) as total_runs,
    COUNT(CASE WHEN tex.status = 'PASSED' THEN 1 END) as passed,
    COUNT(CASE WHEN tex.status = 'FAILED' THEN 1 END) as failed,
    AVG(tex.duration_ms) as avg_duration_ms,
    MAX(tex.started_at) as last_run
FROM test_cases tc
LEFT JOIN test_execution_logs tex ON tc.id = tex.test_case_id
GROUP BY tc.id, tc.title;

-- Представление для edit locks
CREATE OR REPLACE VIEW v_active_edit_locks AS
SELECT 
    *
FROM agent_edit_locks
WHERE expires_at > NOW() AND lock_type = 'EDIT';

COMMENT ON TABLE agent_integration_configs IS 'Конфигурации интеграций агентов с внешними системами';
COMMENT ON TABLE test_case_jira_links IS 'Связи тест-кейсов с Jira issues';
COMMENT ON TABLE test_case_cicd_configs IS 'CI/CD конфигурации для тест-кейсов';
COMMENT ON TABLE test_execution_logs IS 'Логи запусков тестов в CI/CD';
COMMENT ON TABLE test_case_confluence_docs IS 'Документация тест-кейсов в Confluence';
COMMENT ON TABLE agent_edit_locks IS 'Блокировки редактирования для multi-agent editing';
COMMENT ON TABLE edit_conflicts IS 'Конфликты при совместном редактировании';
