ALTER TABLE scheduled_jobs
    ADD COLUMN IF NOT EXISTS time_zone VARCHAR(100) NOT NULL DEFAULT 'Europe/Moscow',
    ADD COLUMN IF NOT EXISTS next_execution_at TIMESTAMP WITH TIME ZONE;

CREATE INDEX IF NOT EXISTS idx_scheduled_jobs_next_execution_at ON scheduled_jobs(next_execution_at);

UPDATE scheduled_jobs
SET next_execution_at = execute_at
WHERE trigger_type = 'ONE_TIME'
  AND next_execution_at IS NULL;

UPDATE scheduled_jobs
SET next_execution_at = COALESCE(last_execution_at, created_at, NOW()) + (interval_ms * INTERVAL '1 millisecond')
WHERE trigger_type = 'INTERVAL'
  AND interval_ms IS NOT NULL
  AND interval_ms > 0
  AND next_execution_at IS NULL;
