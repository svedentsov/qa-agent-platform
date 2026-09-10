-- Dataset payload integrity and domain content identity are different hashes.
-- Keep both in PostgreSQL so DB-only storage can validate both contracts.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

ALTER TABLE push_quality_dataset_artifacts
    ADD COLUMN reference_sha256 CHAR(64);

UPDATE push_quality_dataset_artifacts
   SET reference_sha256 = content_sha256;

ALTER TABLE push_quality_dataset_artifacts
    ALTER COLUMN reference_sha256 SET NOT NULL,
    ADD CONSTRAINT chk_push_quality_dataset_artifact_reference_v814 CHECK (
        reference_sha256 ~ '^[0-9a-f]{64}$'
    );

COMMENT ON COLUMN push_quality_dataset_artifacts.content_sha256 IS
    'SHA-256 of the exact PostgreSQL BYTEA payload.';
COMMENT ON COLUMN push_quality_dataset_artifacts.reference_sha256 IS
    'Domain reference hash: exact content fingerprint for normalized values, payload SHA-256 for opaque imports/candidates.';
