ALTER TABLE scheduled_jobs
    ADD COLUMN IF NOT EXISTS target_type VARCHAR(50),
    ADD COLUMN IF NOT EXISTS target_name VARCHAR(255),
    ADD COLUMN IF NOT EXISTS mapping_level VARCHAR(50),
    ADD COLUMN IF NOT EXISTS owner VARCHAR(255),
    ADD COLUMN IF NOT EXISTS parameter_schema_id VARCHAR(255),
    ADD COLUMN IF NOT EXISTS last_validation_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS last_validation_status VARCHAR(50),
    ADD COLUMN IF NOT EXISTS last_validation_message TEXT;

UPDATE scheduled_jobs
SET target_type = 'PIPELINE',
    target_name = pipeline_name
WHERE pipeline_name IS NOT NULL
  AND target_type IS NULL
  AND target_name IS NULL;

CREATE INDEX IF NOT EXISTS idx_scheduled_jobs_target_type ON scheduled_jobs(target_type);
CREATE INDEX IF NOT EXISTS idx_scheduled_jobs_target_name ON scheduled_jobs(target_name);
CREATE INDEX IF NOT EXISTS idx_scheduled_jobs_last_validation_status ON scheduled_jobs(last_validation_status);
CREATE INDEX IF NOT EXISTS idx_scheduled_jobs_owner ON scheduled_jobs(owner);
