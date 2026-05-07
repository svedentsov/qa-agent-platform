ALTER TABLE job_executions
    ADD COLUMN IF NOT EXISTS scheduled_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS queue_delay_ms BIGINT,
    ADD COLUMN IF NOT EXISTS retry_attempts BIGINT,
    ADD COLUMN IF NOT EXISTS timed_out BOOLEAN,
    ADD COLUMN IF NOT EXISTS failure_type VARCHAR(100),
    ADD COLUMN IF NOT EXISTS handler_class VARCHAR(500),
    ADD COLUMN IF NOT EXISTS trigger_source VARCHAR(100),
    ADD COLUMN IF NOT EXISTS cost DOUBLE PRECISION;

CREATE INDEX IF NOT EXISTS idx_job_executions_scheduled_at ON job_executions(scheduled_at);
CREATE INDEX IF NOT EXISTS idx_job_executions_handler_class ON job_executions(handler_class);
CREATE INDEX IF NOT EXISTS idx_job_executions_trigger_source ON job_executions(trigger_source);
