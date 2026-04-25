-- =====================================================
-- Таблица для отслеживания текущей активности агентов
-- V100: Agent Activity Log
-- =====================================================

-- -----------------------------------------------------
-- Таблица активности агентов
-- -----------------------------------------------------
DO $$
BEGIN
    IF to_regclass('public.agent_activity_log') IS NULL THEN
        CREATE TABLE agent_activity_log
        (
            id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
            agent_name VARCHAR(255) NOT NULL,
            project_id UUID REFERENCES test_case_projects(id) ON DELETE CASCADE,
            test_case_id UUID REFERENCES test_cases(id) ON DELETE CASCADE,
            activity_type VARCHAR(50) NOT NULL,
            -- EDITING, VIEWING, COMMENTING, DELEGATING, APPROVING, TESTING, REVIEWING
            details JSONB,
            status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
            -- ACTIVE, IDLE, DISCONNECTED
            started_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
            last_heartbeat TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
        );
    END IF;
END $$;

-- Индексы для быстрого поиска
DO $$
BEGIN
    IF to_regclass('public.idx_agent_activity_agent') IS NULL THEN
        CREATE INDEX idx_agent_activity_agent ON agent_activity_log (agent_name);
    END IF;
END $$;
CREATE INDEX IF NOT EXISTS idx_agent_activity_case ON agent_activity_log (test_case_id);
CREATE INDEX IF NOT EXISTS idx_agent_activity_project ON agent_activity_log (project_id);
DO $$
BEGIN
    IF to_regclass('public.idx_agent_activity_status') IS NULL THEN
        CREATE INDEX idx_agent_activity_status ON agent_activity_log (status);
    END IF;
END $$;
CREATE INDEX IF NOT EXISTS idx_agent_activity_type ON agent_activity_log (activity_type);
CREATE INDEX IF NOT EXISTS idx_agent_activity_heartbeat ON agent_activity_log (last_heartbeat);

-- Составной индекс для поиска активных сессий по тест-кейсу
CREATE INDEX IF NOT EXISTS idx_agent_activity_case_status ON agent_activity_log (test_case_id, status);

-- Составной индекс для поиска активных сессий по проекту
CREATE INDEX IF NOT EXISTS idx_agent_activity_project_status ON agent_activity_log (project_id, status);

-- -----------------------------------------------------
-- Представление для текущей активности
-- -----------------------------------------------------
CREATE OR REPLACE VIEW current_agent_activity AS
SELECT 
    aal.*,
    tc.title as test_case_title,
    p.name as project_name,
    EXTRACT(EPOCH FROM (NOW() - aal.last_heartbeat)) as seconds_since_heartbeat
FROM agent_activity_log aal
LEFT JOIN test_cases tc ON aal.test_case_id = tc.id
LEFT JOIN test_case_projects p ON aal.project_id = p.id
WHERE aal.status = 'ACTIVE'
ORDER BY aal.last_heartbeat DESC;

-- -----------------------------------------------------
-- Функция для автоматической очистки неактивных сессий
-- -----------------------------------------------------
CREATE OR REPLACE FUNCTION cleanup_stale_activities(
    timeout_seconds INTEGER DEFAULT 300
)
RETURNS INTEGER AS $$
DECLARE
    deleted_count INTEGER;
BEGIN
    UPDATE agent_activity_log
    SET status = 'DISCONNECTED'
    WHERE status = 'ACTIVE'
      AND last_heartbeat < NOW() - (timeout_seconds || ' seconds')::INTERVAL;
    
    GET DIAGNOSTICS deleted_count = ROW_COUNT;
    
    RETURN deleted_count;
END;
$$ LANGUAGE plpgsql;

-- -----------------------------------------------------
-- Комментарии к таблице
-- -----------------------------------------------------
COMMENT ON TABLE agent_activity_log IS 'Текущая активность агентов в реальном времени';
COMMENT ON COLUMN agent_activity_log.agent_name IS 'Имя агента';
COMMENT ON COLUMN agent_activity_log.project_id IS 'ID проекта (опционально)';
COMMENT ON COLUMN agent_activity_log.test_case_id IS 'ID тест-кейса (опционально)';
COMMENT ON COLUMN agent_activity_log.activity_type IS 'Тип активности: EDITING, VIEWING, COMMENTING, DELEGATING, APPROVING, TESTING, REVIEWING';
COMMENT ON COLUMN agent_activity_log.details IS 'Дополнительные детали активности в JSON формате';
COMMENT ON COLUMN agent_activity_log.status IS 'Статус сессии: ACTIVE, IDLE, DISCONNECTED';
COMMENT ON COLUMN agent_activity_log.started_at IS 'Время начала активности';
COMMENT ON COLUMN agent_activity_log.last_heartbeat IS 'Время последнего heartbeat от агента';
