CREATE TABLE IF NOT EXISTS artifact_run_stages (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id UUID NOT NULL REFERENCES artifact_runs(id) ON DELETE CASCADE,
    stage VARCHAR(80) NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'RUNNING',
    message TEXT,
    input_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    output_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    error_message TEXT,
    started_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    completed_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_artifact_run_stages_status
        CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED', 'SKIPPED', 'CANCELLED'))
);

CREATE INDEX IF NOT EXISTS idx_artifact_run_stages_run_started
    ON artifact_run_stages(run_id, started_at ASC, created_at ASC);

CREATE INDEX IF NOT EXISTS idx_artifact_run_stages_run_stage
    ON artifact_run_stages(run_id, stage, started_at ASC);

COMMENT ON TABLE artifact_run_stages IS 'Typed persisted stage records for artifact agent runtime inspection and replay.';
