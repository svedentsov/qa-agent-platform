-- V79: Agent Performance Metrics and Collaboration Scoring
-- Добавляет таблицы для метрик эффективности агентов и оценки сотрудничества

-- Добавляем колонки period_start и period_end если их нет (таблица уже создана в V78)
-- Используем блок DO для обратной совместимости
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name = 'agent_performance_metrics' AND column_name = 'period_start') THEN
        ALTER TABLE agent_performance_metrics ADD COLUMN period_start TIMESTAMP WITH TIME ZONE;
    END IF;
END $$;

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name = 'agent_performance_metrics' AND column_name = 'period_end') THEN
        ALTER TABLE agent_performance_metrics ADD COLUMN period_end TIMESTAMP WITH TIME ZONE;
    END IF;
END $$;

-- Индексы для метрик (создаём только если не существуют)
CREATE INDEX IF NOT EXISTS idx_agent_perf_agent_project ON agent_performance_metrics(agent_name, project_id);
CREATE INDEX IF NOT EXISTS idx_agent_perf_period ON agent_performance_metrics(period_start, period_end);
CREATE INDEX IF NOT EXISTS idx_agent_perf_score ON agent_performance_metrics(collaboration_score DESC);

-- Таблица детального покрытия агентов (по доменам, типам тестов, компонентам)
-- Внимание: agent_coverage_matrix уже существует как VIEW в V78, поэтому используем другое имя
CREATE TABLE IF NOT EXISTS agent_coverage_detail (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    agent_name VARCHAR(255) NOT NULL,
    project_id UUID REFERENCES test_case_projects(id) ON DELETE CASCADE,
    
    -- Тип покрытия
    coverage_type VARCHAR(50) NOT NULL, -- 'DOMAIN', 'TEST_TYPE', 'COMPONENT', 'FEATURE'
    coverage_key VARCHAR(255) NOT NULL, -- значение (domain name, test type, etc.)
    
    -- Метрики
    test_cases_count INTEGER DEFAULT 0,
    coverage_percentage DECIMAL(5,2) DEFAULT 0,
    last_activity_at TIMESTAMP WITH TIME ZONE,
    is_active BOOLEAN DEFAULT TRUE,
    
    created_at TIMESTAMP WITH TIME ZONE DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE DEFAULT NOW(),
    
    UNIQUE(agent_name, project_id, coverage_type, coverage_key)
);

-- Индексы для детального покрытия
CREATE INDEX IF NOT EXISTS idx_agent_cov_detail_agent ON agent_coverage_detail(agent_name, project_id);
CREATE INDEX IF NOT EXISTS idx_agent_cov_detail_type ON agent_coverage_detail(coverage_type);

-- Таблица истории collaboration score
CREATE TABLE IF NOT EXISTS collaboration_score_history (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    agent_name VARCHAR(255) NOT NULL,
    project_id UUID REFERENCES test_case_projects(id) ON DELETE CASCADE,
    
    -- Компоненты score
    task_completion_score DECIMAL(5,2) DEFAULT 0,
    quality_score DECIMAL(5,2) DEFAULT 0,
    cooperation_score DECIMAL(5,2) DEFAULT 0,
    responsiveness_score DECIMAL(5,2) DEFAULT 0,
    
    -- Итоговый score
    total_score DECIMAL(5,2) DEFAULT 0,
    
    -- Детализация
    peer_interactions INTEGER DEFAULT 0,
    successful_collaborations INTEGER DEFAULT 0,
    conflict_resolutions INTEGER DEFAULT 0,
    
    period_start TIMESTAMP WITH TIME ZONE NOT NULL,
    period_end TIMESTAMP WITH TIME ZONE NOT NULL,
    
    created_at TIMESTAMP WITH TIME ZONE DEFAULT NOW(),
    
    UNIQUE(agent_name, project_id, period_start)
);

-- Таблица комментариев агентов
CREATE TABLE IF NOT EXISTS agent_comments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    test_case_id UUID REFERENCES test_cases(id) ON DELETE CASCADE,
    project_id UUID REFERENCES test_case_projects(id) ON DELETE CASCADE,
    
    -- Автор комментария
    author_agent VARCHAR(255) NOT NULL,
    author_type VARCHAR(20) NOT NULL, -- 'AGENT', 'HUMAN', 'SYSTEM'
    
    -- Содержание
    content TEXT NOT NULL,
    comment_type VARCHAR(50) NOT NULL, -- 'REVIEW', 'SUGGESTION', 'QUESTION', 'ISSUE', 'RESOLUTION'
    
    -- Упоминания (@agent)
    mentions VARCHAR(255)[], -- массив упомянутых агентов
    
    -- Связанные сущности
    parent_comment_id UUID REFERENCES agent_comments(id),
    related_test_case_id UUID REFERENCES test_cases(id),
    related_delegation_id UUID,
    
    -- Статус
    is_resolved BOOLEAN DEFAULT FALSE,
    resolved_by VARCHAR(255),
    resolved_at TIMESTAMP WITH TIME ZONE,
    
    -- Реакции
    reactions JSONB DEFAULT '{}',
    
    created_at TIMESTAMP WITH TIME ZONE DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE DEFAULT NOW()
);

-- Индексы для комментариев
CREATE INDEX idx_agent_comments_testcase ON agent_comments(test_case_id, project_id);
CREATE INDEX idx_agent_comments_author ON agent_comments(author_agent);
CREATE INDEX idx_agent_comments_mentions ON agent_comments USING GIN(mentions);
CREATE INDEX idx_agent_comments_type ON agent_comments(comment_type);

-- Таблица real-time активности
CREATE TABLE IF NOT EXISTS agent_activity_log (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    agent_name VARCHAR(255) NOT NULL,
    project_id UUID REFERENCES test_case_projects(id) ON DELETE CASCADE,
    test_case_id UUID REFERENCES test_cases(id) ON DELETE CASCADE,
    
    -- Тип активности
    activity_type VARCHAR(50) NOT NULL, -- 'EDITING', 'VIEWING', 'COMMENTING', 'DELEGATING', 'APPROVING'
    
    -- Детали
    details JSONB DEFAULT '{}',
    
    -- Статус (для editing)
    status VARCHAR(20) DEFAULT 'ACTIVE', -- 'ACTIVE', 'IDLE', 'DISCONNECTED'
    
    -- Timestamp
    started_at TIMESTAMP WITH TIME ZONE DEFAULT NOW(),
    last_heartbeat TIMESTAMP WITH TIME ZONE DEFAULT NOW()
);

-- Индексы для activity log
CREATE INDEX idx_agent_activity_agent ON agent_activity_log(agent_name, project_id);
CREATE INDEX idx_agent_activity_testcase ON agent_activity_log(test_case_id);
CREATE INDEX idx_agent_activity_status ON agent_activity_log(status);

-- Представление для агрегации метрик агентов
CREATE OR REPLACE VIEW v_agent_performance_summary AS
SELECT 
    agent_name,
    project_id,
    COUNT(*) as periods_count,
    AVG(CASE WHEN total_tasks > 0 THEN completed_tasks::DECIMAL / total_tasks * 100 ELSE 0 END) as avg_success_rate,
    AVG(collaboration_score) as avg_collaboration_score,
    SUM(completed_tasks) as total_tasks_completed,
    SUM(failed_tasks) as total_tasks_failed,
    SUM(0) as total_collaborations,
    MAX(calculated_at) as last_updated
FROM agent_performance_metrics
GROUP BY agent_name, project_id;

-- Представление для детального покрытия агентов
CREATE OR REPLACE VIEW v_agent_coverage_summary AS
SELECT 
    agent_name,
    project_id,
    coverage_type,
    COUNT(*) as coverage_areas,
    AVG(coverage_percentage) as avg_coverage,
    SUM(test_cases_count) as total_test_cases
FROM agent_coverage_detail
WHERE is_active = TRUE
GROUP BY agent_name, project_id, coverage_type;

-- Функция для расчёта collaboration score
CREATE OR REPLACE FUNCTION calculate_collaboration_score(
    p_agent_name VARCHAR,
    p_project_id UUID,
    p_period_start TIMESTAMP WITH TIME ZONE,
    p_period_end TIMESTAMP WITH TIME ZONE
) RETURNS DECIMAL(5,2) AS $$
DECLARE
    v_task_score DECIMAL(5,2);
    v_quality_score DECIMAL(5,2);
    v_coop_score DECIMAL(5,2);
    v_resp_score DECIMAL(5,2);
    v_total_score DECIMAL(5,2);
BEGIN
    -- Task completion score (40%)
    SELECT 
        CASE 
            WHEN SUM(total_tasks) > 0 
            THEN (SUM(completed_tasks)::DECIMAL / SUM(total_tasks)) * 100 
            ELSE 0 
        END
    INTO v_task_score
    FROM agent_performance_metrics
    WHERE agent_name = p_agent_name 
      AND project_id = p_project_id
      AND (period_start IS NULL OR period_start >= p_period_start)
      AND (period_end IS NULL OR period_end <= p_period_end);
    
    -- Quality score (25%) - на основе quality_score колонки
    SELECT COALESCE(AVG(quality_score), 0) * 100
    INTO v_quality_score
    FROM agent_performance_metrics
    WHERE agent_name = p_agent_name 
      AND project_id = p_project_id
      AND (period_start IS NULL OR period_start >= p_period_start)
      AND (period_end IS NULL OR period_end <= p_period_end);
    
    -- Cooperation score (20%) - на основе collaboration_score колонки
    SELECT COALESCE(AVG(collaboration_score), 0) * 100
    INTO v_coop_score
    FROM agent_performance_metrics
    WHERE agent_name = p_agent_name 
      AND project_id = p_project_id
      AND (period_start IS NULL OR period_start >= p_period_start)
      AND (period_end IS NULL OR period_end <= p_period_end);
    
    -- Responsiveness score (15%) - дефолтное значение т.к. нет avg_response_time_ms
    v_resp_score := 50;
    
    -- Weighted total
    v_total_score := (v_task_score * 0.40) + (v_quality_score * 0.25) + 
                    (v_coop_score * 0.20) + (v_resp_score * 0.15);
    
    RETURN LEAST(100, GREATEST(0, v_total_score));
END;
$$ LANGUAGE plpgsql;

-- Триггер для обновления updated_at
CREATE OR REPLACE FUNCTION update_timestamp()
RETURNS TRIGGER AS $$
BEGIN
    NEW.updated_at = NOW();
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_agent_perf_updated
    BEFORE UPDATE ON agent_performance_metrics
    FOR EACH ROW EXECUTE FUNCTION update_timestamp();

CREATE TRIGGER trg_agent_cov_detail_updated
    BEFORE UPDATE ON agent_coverage_detail
    FOR EACH ROW EXECUTE FUNCTION update_timestamp();

CREATE TRIGGER trg_agent_comment_updated
    BEFORE UPDATE ON agent_comments
    FOR EACH ROW EXECUTE FUNCTION update_timestamp();

-- Комментарий
COMMENT ON TABLE agent_performance_metrics IS 'Метрики производительности агентов';
COMMENT ON TABLE agent_coverage_detail IS 'Детальное покрытие агентов (по доменам, типам тестов, компонентам)';
COMMENT ON TABLE collaboration_score_history IS 'История изменения collaboration score';
COMMENT ON TABLE agent_comments IS 'Комментарии агентов к тест-кейсам';
COMMENT ON TABLE agent_activity_log IS 'Лог активности агентов для real-time мониторинга';
