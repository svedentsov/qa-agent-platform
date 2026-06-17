CREATE TABLE IF NOT EXISTS artifact_eval_runs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    dataset_id VARCHAR(160),
    artifact_type VARCHAR(120),
    status VARCHAR(30) NOT NULL DEFAULT 'RUNNING',
    verdict VARCHAR(30),
    score DOUBLE PRECISION,
    total_results INTEGER NOT NULL DEFAULT 0,
    passed_results INTEGER NOT NULL DEFAULT 0,
    failed_results INTEGER NOT NULL DEFAULT 0,
    request_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    summary_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    requested_by VARCHAR(255),
    started_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    completed_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_artifact_eval_runs_status
        CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED')),
    CONSTRAINT chk_artifact_eval_runs_verdict
        CHECK (verdict IS NULL OR verdict IN ('PASS', 'REQUIRES_REVIEW', 'FAIL', 'ERROR'))
);

CREATE TABLE IF NOT EXISTS artifact_eval_results (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    eval_run_id UUID NOT NULL REFERENCES artifact_eval_runs(id) ON DELETE CASCADE,
    run_id UUID NOT NULL REFERENCES artifact_runs(id) ON DELETE CASCADE,
    artifact_id UUID,
    dataset_id VARCHAR(160),
    artifact_type VARCHAR(120),
    verdict VARCHAR(30) NOT NULL,
    score DOUBLE PRECISION,
    passed BOOLEAN NOT NULL DEFAULT FALSE,
    error_message TEXT,
    evaluation_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_artifact_eval_results_verdict
        CHECK (verdict IN ('PASS', 'REQUIRES_REVIEW', 'FAIL', 'ERROR'))
);

CREATE INDEX IF NOT EXISTS idx_artifact_eval_runs_created
    ON artifact_eval_runs(created_at DESC);

CREATE INDEX IF NOT EXISTS idx_artifact_eval_runs_dataset
    ON artifact_eval_runs(dataset_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_artifact_eval_results_eval_run
    ON artifact_eval_results(eval_run_id, created_at ASC);

CREATE INDEX IF NOT EXISTS idx_artifact_eval_results_run
    ON artifact_eval_results(run_id, created_at DESC);

COMMENT ON TABLE artifact_eval_runs IS 'Offline golden evaluation batches for artifact-agent runs.';
COMMENT ON TABLE artifact_eval_results IS 'Per-run golden evaluation results captured under an offline artifact eval run.';
