ALTER TABLE scheduled_jobs
    ADD COLUMN IF NOT EXISTS project_id UUID,
    ADD COLUMN IF NOT EXISTS pipeline_name VARCHAR(255);

CREATE INDEX IF NOT EXISTS idx_scheduled_jobs_project_id ON scheduled_jobs(project_id);
CREATE INDEX IF NOT EXISTS idx_scheduled_jobs_pipeline_name ON scheduled_jobs(pipeline_name);
