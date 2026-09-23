-- P2 atomic import commit state.  Canonical values remain only in PostgreSQL
-- staging and are committed under one dataset successor revision.

ALTER TABLE push_quality_dataset_import_jobs
    ADD COLUMN committed_revision BIGINT;

ALTER TABLE push_quality_dataset_import_rows
    ADD COLUMN input_sha256 CHAR(64),
    ADD COLUMN oracle_sha256 CHAR(64);

-- NOT VALID preserves historical staging metadata without treating a row that
-- lacks canonical hashes as commit-ready.  Every new or changed row must carry
-- both hashes exactly when it carries a canonical valid/committed payload.
ALTER TABLE push_quality_dataset_import_rows
    ADD CONSTRAINT ck_push_quality_dataset_import_row_commit_shape_v908 CHECK (
        (
            validation_status IN ('VALID', 'COMMITTED')
            AND input_sha256 ~ '^[0-9a-f]{64}$'
            AND oracle_sha256 ~ '^[0-9a-f]{64}$'
        )
        OR (
            validation_status NOT IN ('VALID', 'COMMITTED')
            AND input_sha256 IS NULL
            AND oracle_sha256 IS NULL
        )
    ) NOT VALID;

-- A completed job records exactly one successor revision.  A job without that
-- immutable receipt cannot be replayed as a successful commit.
ALTER TABLE push_quality_dataset_import_jobs
    ADD CONSTRAINT ck_push_quality_dataset_import_job_commit_shape_v908 CHECK (
        (
            status = 'COMPLETED'
            AND committed_revision > base_revision
            AND failure_code IS NULL
            AND completed_at IS NOT NULL
        )
        OR (
            status <> 'COMPLETED'
            AND committed_revision IS NULL
        )
    ) NOT VALID;
