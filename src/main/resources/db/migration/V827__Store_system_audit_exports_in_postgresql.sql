-- Never abandon existing filesystem exports. The local installation has no export jobs.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM audit_export_jobs WHERE artifact_ref IS NOT NULL
               AND artifact_cleaned_at IS NULL) THEN
        RAISE EXCEPTION 'AUDIT_EXPORT_DATABASE_CUTOVER_REQUIRES_VERIFIED_LEGACY_MIGRATION'
            USING ERRCODE = '55000';
    END IF;
END;
$$;

CREATE TABLE audit_export_artifacts (
    job_id UUID PRIMARY KEY REFERENCES audit_export_jobs(job_id) ON DELETE CASCADE,
    payload BYTEA NOT NULL,
    payload_sha256 VARCHAR(64) NOT NULL CHECK (payload_sha256 ~ '^[0-9a-f]{64}$'),
    row_count INTEGER NOT NULL CHECK (row_count BETWEEN 0 AND 1000000),
    byte_count BIGINT NOT NULL CHECK (byte_count BETWEEN 0 AND 1073741824),
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT audit_export_artifact_size CHECK (octet_length(payload) = byte_count),
    CONSTRAINT audit_export_artifact_digest CHECK (encode(sha256(payload), 'hex') = payload_sha256)
);

COMMENT ON TABLE audit_export_artifacts IS
    'Системный аудит: экспорт только в PostgreSQL, без шифрования, ключей или файловых копий.';

REVOKE ALL ON audit_export_artifacts FROM PUBLIC;
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        REVOKE ALL ON audit_export_artifacts FROM qa_runtime;
        GRANT SELECT, INSERT, DELETE ON audit_export_artifacts TO qa_runtime;
    END IF;
END;
$$;
