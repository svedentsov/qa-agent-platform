ALTER TABLE artifact_runs
    ADD COLUMN IF NOT EXISTS idempotency_key VARCHAR(160);

CREATE UNIQUE INDEX IF NOT EXISTS uq_artifact_runs_template_idempotency_key
    ON artifact_runs(template_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;
