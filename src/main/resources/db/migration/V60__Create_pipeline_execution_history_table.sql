-- Таблица для хранения истории запусков пайплайнов с детальной статистикой.
CREATE TABLE IF NOT EXISTS pipeline_execution_history
(
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    pipeline_name       VARCHAR(255)             NOT NULL,
    status              VARCHAR(50)              NOT NULL,
    triggered_by        VARCHAR(255),
    input_arguments     JSONB,
    output_result       JSONB,
    error_message       TEXT,
    started_at          TIMESTAMP WITH TIME ZONE NOT NULL,
    completed_at        TIMESTAMP WITH TIME ZONE,
    duration_ms         BIGINT,
    stage_results       JSONB
);

CREATE INDEX IF NOT EXISTS idx_peh_pipeline_name ON pipeline_execution_history (pipeline_name);
CREATE INDEX IF NOT EXISTS idx_peh_status ON pipeline_execution_history (status);
CREATE INDEX IF NOT EXISTS idx_peh_started_at ON pipeline_execution_history (started_at DESC);
CREATE INDEX IF NOT EXISTS idx_peh_pipeline_status ON pipeline_execution_history (pipeline_name, status);

-- Комментарии к таблице
COMMENT ON TABLE pipeline_execution_history IS 'История запусков пайплайнов с результатами и метриками';
COMMENT ON COLUMN pipeline_execution_history.pipeline_name IS 'Имя пайплайна';
COMMENT ON COLUMN pipeline_execution_history.status IS 'Статус: RUNNING, COMPLETED, FAILED, CANCELLED, PENDING_APPROVAL';
COMMENT ON COLUMN pipeline_execution_history.triggered_by IS 'Кто запустил (пользователь или система)';
COMMENT ON COLUMN pipeline_execution_history.duration_ms IS 'Длительность выполнения в миллисекундах';
COMMENT ON COLUMN pipeline_execution_history.stage_results IS 'JSON с результатами по этапам';