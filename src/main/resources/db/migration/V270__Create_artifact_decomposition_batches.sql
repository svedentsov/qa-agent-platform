CREATE TABLE IF NOT EXISTS artifact_decomposition_batches (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    source_page_id UUID NOT NULL REFERENCES knowledge_pages(id) ON DELETE CASCADE,
    source_page_title TEXT,
    source_content_hash VARCHAR(128),
    decomposition_run_id UUID REFERENCES knowledge_decomposition_runs(id) ON DELETE SET NULL,
    status VARCHAR(40) NOT NULL DEFAULT 'QUEUED',
    total_runs INTEGER NOT NULL DEFAULT 0,
    queued_runs INTEGER NOT NULL DEFAULT 0,
    running_runs INTEGER NOT NULL DEFAULT 0,
    preview_ready_runs INTEGER NOT NULL DEFAULT 0,
    needs_review_runs INTEGER NOT NULL DEFAULT 0,
    failed_runs INTEGER NOT NULL DEFAULT 0,
    cancelled_runs INTEGER NOT NULL DEFAULT 0,
    run_ids_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    options_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    requested_by VARCHAR(255),
    started_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_artifact_decomposition_batches_status
        CHECK (status IN ('QUEUED', 'RUNNING', 'COMPLETED', 'NEEDS_REVIEW', 'COMPLETED_WITH_ERRORS', 'CANCELLED'))
);

CREATE INDEX IF NOT EXISTS idx_artifact_decomposition_batches_source_created
    ON artifact_decomposition_batches(source_page_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_artifact_decomposition_batches_status_created
    ON artifact_decomposition_batches(status, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_artifact_decomposition_batches_decomposition_run
    ON artifact_decomposition_batches(decomposition_run_id)
    WHERE decomposition_run_id IS NOT NULL;
