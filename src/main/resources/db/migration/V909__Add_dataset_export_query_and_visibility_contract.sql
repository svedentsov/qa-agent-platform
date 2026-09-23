-- P2-09: durable exact-query export coordinates.  Payload remains exclusively
-- in push_quality_dataset_export_artifacts and never uses a filesystem path.

ALTER TABLE push_quality_dataset_export_jobs
    ADD COLUMN export_contract_version VARCHAR(120) NOT NULL
        DEFAULT 'push-dataset-export-v1',
    ADD COLUMN oracle_profile VARCHAR(16) NOT NULL DEFAULT 'REDACTED',
    ADD COLUMN query_spec JSONB NOT NULL DEFAULT '{}'::jsonb,
    ADD COLUMN manifest_sha256 CHAR(64);

ALTER TABLE push_quality_dataset_export_jobs
    ADD CONSTRAINT ck_push_quality_dataset_export_job_contract_v909 CHECK (
        export_contract_version = 'push-dataset-export-v1'
        AND oracle_profile IN ('REDACTED', 'PRIVILEGED')
        AND jsonb_typeof(query_spec) = 'object'
        AND (
            manifest_sha256 IS NULL
            OR manifest_sha256 ~ '^[0-9a-f]{64}$'
        )
        AND (
            status <> 'COMPLETED'
            OR (
                exported_row_count IS NOT NULL
                AND artifact_sha256 IS NOT NULL
                AND artifact_size_bytes IS NOT NULL
                AND manifest_sha256 IS NOT NULL
                AND completed_at IS NOT NULL
            )
        )
    );

COMMENT ON COLUMN push_quality_dataset_export_jobs.query_spec IS
    'Canonical bounded selection stored for the P2-10 worker; it contains no exported payload.';
COMMENT ON COLUMN push_quality_dataset_export_jobs.oracle_profile IS
    'REDACTED has no oracle or derived-label side channels; PRIVILEGED requires oracle reauthorization.';
