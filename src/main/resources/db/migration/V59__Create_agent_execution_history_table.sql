-- Таблица для хранения истории запусков отдельных агентов
CREATE TABLE IF NOT EXISTS agent_execution_history
(
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    agent_name          VARCHAR(255)             NOT NULL,
    pipeline_name       VARCHAR(255),
    execution_id        UUID,                    -- ссылка на pipeline_executions если часть пайплайна
    status              VARCHAR(50)              NOT NULL,
    input_payload       JSONB,
    output_result       JSONB,
    summary             TEXT,
    error_message       TEXT,
    duration_ms         BIGINT,
    started_at          TIMESTAMP WITH TIME ZONE NOT NULL,
    completed_at        TIMESTAMP WITH TIME ZONE,
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

-- Индексы для часто используемых запросов
CREATE INDEX IF NOT EXISTS idx_agent_exec_agent_name ON agent_execution_history (agent_name);
CREATE INDEX IF NOT EXISTS idx_agent_exec_status ON agent_execution_history (status);
CREATE INDEX IF NOT EXISTS idx_agent_exec_started_at ON agent_execution_history (started_at DESC);
CREATE INDEX IF NOT EXISTS idx_agent_exec_pipeline ON agent_execution_history (pipeline_name);
CREATE INDEX IF NOT EXISTS idx_agent_exec_execution_id ON agent_execution_history (execution_id);

-- Комментарии к колонкам
COMMENT ON TABLE agent_execution_history IS 'История запусков AI-агентов с результатами и метриками';
COMMENT ON COLUMN agent_execution_history.agent_name IS 'Имя агента (например, test-case-generator)';
COMMENT ON COLUMN agent_execution_history.pipeline_name IS 'Имя пайплайна, если агент запущен в составе пайплайна';
COMMENT ON COLUMN agent_execution_history.execution_id IS 'Ссылка на запись в pipeline_executions, если это часть пайплайна';
COMMENT ON COLUMN agent_execution_history.status IS 'Статус выполнения: SUCCESS, FAILURE, RUNNING';
COMMENT ON COLUMN agent_execution_history.duration_ms IS 'Длительность выполнения в миллисекундах';