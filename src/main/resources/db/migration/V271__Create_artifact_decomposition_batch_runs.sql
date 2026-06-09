CREATE TABLE IF NOT EXISTS artifact_decomposition_batch_runs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    batch_id UUID NOT NULL REFERENCES artifact_decomposition_batches(id) ON DELETE CASCADE,
    template_id UUID REFERENCES agent_templates(id) ON DELETE SET NULL,
    template_key VARCHAR(255),
    template_name TEXT,
    artifact_type VARCHAR(120),
    ordinal INTEGER NOT NULL,
    run_id UUID REFERENCES artifact_runs(id) ON DELETE SET NULL,
    status VARCHAR(40) NOT NULL DEFAULT 'QUEUED',
    error_message TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_artifact_decomposition_batch_runs_status
        CHECK (status IN ('QUEUED', 'RUNNING', 'PREVIEW_READY', 'NEEDS_REVIEW', 'APPROVED', 'PUBLISHED', 'FAILED', 'CANCELLED'))
);

CREATE UNIQUE INDEX IF NOT EXISTS ux_artifact_decomposition_batch_runs_ordinal
    ON artifact_decomposition_batch_runs(batch_id, ordinal);

CREATE INDEX IF NOT EXISTS idx_artifact_decomposition_batch_runs_batch
    ON artifact_decomposition_batch_runs(batch_id, ordinal);

CREATE INDEX IF NOT EXISTS idx_artifact_decomposition_batch_runs_run
    ON artifact_decomposition_batch_runs(run_id)
    WHERE run_id IS NOT NULL;

INSERT INTO artifact_decomposition_batch_runs (
    batch_id,
    template_id,
    template_key,
    template_name,
    artifact_type,
    ordinal,
    run_id,
    status,
    error_message,
    created_at,
    updated_at
)
SELECT
    batch.id,
    run.template_id,
    template.key,
    template.name,
    run.artifact_type,
    entry.ordinal::INTEGER,
    run.id,
    run.status,
    run.error_message,
    COALESCE(run.created_at, batch.created_at, CURRENT_TIMESTAMP),
    COALESCE(run.updated_at, batch.updated_at, CURRENT_TIMESTAMP)
FROM artifact_decomposition_batches batch
CROSS JOIN LATERAL jsonb_array_elements_text(batch.run_ids_json) WITH ORDINALITY AS entry(run_id_text, ordinal)
JOIN artifact_runs run ON run.id = CASE
    WHEN entry.run_id_text ~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
        THEN entry.run_id_text::UUID
    ELSE NULL
END
LEFT JOIN agent_templates template ON template.id = run.template_id
ON CONFLICT (batch_id, ordinal) DO NOTHING;
