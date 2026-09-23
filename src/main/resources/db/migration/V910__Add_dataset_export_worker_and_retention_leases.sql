-- P2-10: independent bounded worker and retention state for dataset exports.
-- Payload remains PostgreSQL-only; no filesystem queue, spool or recovery path.

ALTER TABLE push_quality_dataset_export_jobs
    ADD COLUMN worker_eligible BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN lease_token UUID,
    ADD COLUMN attempt_count INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN next_attempt_at TIMESTAMPTZ;

-- Before P2-10 only the synchronous request path could create a RUNNING row
-- without a durable worker lease. It must never be claimed by the new worker.
UPDATE push_quality_dataset_export_jobs
   SET worker_eligible = FALSE
 WHERE status = 'RUNNING'
   AND lease_owner IS NULL;

UPDATE push_quality_dataset_export_jobs
   SET next_attempt_at = created_at
 WHERE next_attempt_at IS NULL;

ALTER TABLE push_quality_dataset_export_jobs
    ALTER COLUMN next_attempt_at SET NOT NULL,
    ADD CONSTRAINT ck_push_quality_dataset_export_job_worker_v910 CHECK (
        attempt_count >= 0
        AND next_attempt_at >= created_at
        AND (
            lease_token IS NULL
            OR lease_owner IS NOT NULL
        )
    );

CREATE INDEX ix_push_quality_dataset_export_job_worker_ready_v910
    ON push_quality_dataset_export_jobs (
        next_attempt_at,
        created_at,
        id
    )
    WHERE worker_eligible
      AND status = 'PENDING';

CREATE INDEX ix_push_quality_dataset_export_job_worker_lease_v910
    ON push_quality_dataset_export_jobs (
        lease_expires_at,
        id
    )
    WHERE worker_eligible
      AND status = 'RUNNING';

ALTER TABLE push_quality_dataset_export_artifacts
    ADD COLUMN retention_status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    ADD COLUMN retention_attempt_count INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN retention_next_attempt_at TIMESTAMPTZ,
    ADD COLUMN retention_lease_owner VARCHAR(255),
    ADD COLUMN retention_lease_token UUID,
    ADD COLUMN retention_lease_expires_at TIMESTAMPTZ,
    ADD COLUMN purged_at TIMESTAMPTZ;

UPDATE push_quality_dataset_export_artifacts
   SET retention_next_attempt_at = expires_at
 WHERE retention_next_attempt_at IS NULL;

ALTER TABLE push_quality_dataset_export_artifacts
    ALTER COLUMN retention_next_attempt_at SET NOT NULL,
    ALTER COLUMN payload DROP NOT NULL,
    DROP CONSTRAINT ck_push_quality_dataset_export_artifact_shape_v899,
    ADD CONSTRAINT ck_push_quality_dataset_export_artifact_shape_v910 CHECK (
        export_format IN ('CSV', 'JSON')
        AND content_sha256 ~ '^[0-9a-f]{64}$'
        AND content_length > 0
        AND expires_at > created_at
        AND expires_at <= created_at + INTERVAL '24 hours'
        AND retention_status IN ('ACTIVE', 'RUNNING', 'PURGED', 'FAILED')
        AND retention_attempt_count BETWEEN 0 AND 10
        AND retention_next_attempt_at >= created_at
        AND (
            retention_status = 'RUNNING'
            AND retention_lease_owner IS NOT NULL
            AND retention_lease_token IS NOT NULL
            AND retention_lease_expires_at IS NOT NULL
            OR retention_status <> 'RUNNING'
            AND retention_lease_owner IS NULL
            AND retention_lease_token IS NULL
            AND retention_lease_expires_at IS NULL
        )
        AND (
            retention_status = 'PURGED'
            AND payload IS NULL
            AND purged_at IS NOT NULL
            OR retention_status <> 'PURGED'
            AND payload IS NOT NULL
            AND octet_length(payload) > 0
            AND content_sha256 = encode(digest(payload, 'sha256'), 'hex')
            AND content_length = octet_length(payload)
            AND purged_at IS NULL
        )
    );

CREATE INDEX ix_push_quality_dataset_export_artifact_retention_ready_v910
    ON push_quality_dataset_export_artifacts (
        retention_next_attempt_at,
        expires_at,
        export_job_id
    )
    WHERE retention_status = 'ACTIVE';

CREATE INDEX ix_push_quality_dataset_export_artifact_retention_lease_v910
    ON push_quality_dataset_export_artifacts (
        retention_lease_expires_at,
        export_job_id
    )
    WHERE retention_status = 'RUNNING';

COMMENT ON COLUMN push_quality_dataset_export_jobs.worker_eligible IS
    'Only async PENDING exports may be claimed by the P2-10 dataset export worker.';
COMMENT ON COLUMN push_quality_dataset_export_jobs.lease_token IS
    'Fencing token owned only by the dedicated dataset export worker.';
COMMENT ON COLUMN push_quality_dataset_export_artifacts.retention_status IS
    'Independent P2-10 fenced retention state; PURGED has no payload.';
