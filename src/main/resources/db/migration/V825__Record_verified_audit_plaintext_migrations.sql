-- Metadata-only durable receipts. Test values remain in the existing BYTEA store.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

CREATE TABLE push_quality_artifact_migration_receipts (
    project_id UUID NOT NULL,
    run_id UUID NOT NULL,
    artifact_key VARCHAR(160) NOT NULL,
    file_sha256 CHAR(64) NOT NULL CHECK (file_sha256 ~ '^[0-9a-f]{64}$'),
    file_bytes BIGINT NOT NULL CHECK (file_bytes > 0),
    plaintext_sha256 CHAR(64) NOT NULL CHECK (plaintext_sha256 ~ '^[0-9a-f]{64}$'),
    plaintext_bytes INTEGER NOT NULL CHECK (plaintext_bytes BETWEEN 1 AND 67108864),
    committed_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    verified_at TIMESTAMPTZ,
    source_deleted_at TIMESTAMPTZ,
    PRIMARY KEY (project_id,run_id,artifact_key),
    FOREIGN KEY (project_id,run_id) REFERENCES push_quality_dataset_run_artifact_scopes(project_id,run_id) ON DELETE RESTRICT,
    CHECK (verified_at IS NULL OR verified_at >= committed_at),
    CHECK (source_deleted_at IS NULL OR (verified_at IS NOT NULL AND source_deleted_at >= verified_at))
);
CREATE FUNCTION guard_audit_plaintext_migration_receipt_v825()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' OR
        (to_jsonb(NEW) - ARRAY['verified_at','source_deleted_at']) IS DISTINCT FROM
        (to_jsonb(OLD) - ARRAY['verified_at','source_deleted_at']) OR
        (OLD.verified_at IS NOT NULL AND NEW.verified_at IS DISTINCT FROM OLD.verified_at) OR
        (OLD.source_deleted_at IS NOT NULL AND NEW.source_deleted_at IS DISTINCT FROM OLD.source_deleted_at)
    THEN
        RAISE EXCEPTION 'Audit migration receipt identity is immutable' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_audit_plaintext_migration_receipt_v825 BEFORE UPDATE OR DELETE
    ON push_quality_artifact_migration_receipts FOR EACH ROW EXECUTE FUNCTION guard_audit_plaintext_migration_receipt_v825();
REVOKE ALL ON TABLE push_quality_artifact_migration_receipts FROM PUBLIC;
REVOKE ALL ON FUNCTION guard_audit_plaintext_migration_receipt_v825() FROM PUBLIC;
DO $$
DECLARE role_name TEXT;
BEGIN
    FOREACH role_name IN ARRAY ARRAY['qa_runtime','qa_audit_query','qa_audit_retention','qa_audit_retention_operator'] LOOP
        IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname=role_name) THEN
            EXECUTE format('REVOKE ALL ON TABLE push_quality_artifact_migration_receipts FROM %I',role_name);
        END IF;
    END LOOP;
    IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname='qa_runtime') THEN
        GRANT SELECT ON TABLE push_quality_artifact_migration_receipts TO qa_runtime;
    END IF;
END;
$$;
