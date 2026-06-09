ALTER TABLE artifact_decomposition_batches
    ADD COLUMN IF NOT EXISTS idempotency_key VARCHAR(128);

CREATE UNIQUE INDEX IF NOT EXISTS ux_artifact_decomposition_batches_idempotency
    ON artifact_decomposition_batches(idempotency_key)
    WHERE idempotency_key IS NOT NULL;
