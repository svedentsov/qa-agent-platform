-- Exact dataset launches must not create file copies when entering the normal
-- evaluation pipeline. The scope marker survives payload retention, so a missing
-- database artifact can never switch the run back to filesystem storage.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

CREATE TABLE push_quality_dataset_run_artifact_scopes (
    run_id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    UNIQUE (project_id, run_id)
);

CREATE TABLE push_quality_dataset_run_artifacts (
    project_id UUID NOT NULL,
    run_id UUID NOT NULL,
    artifact_key VARCHAR(160) NOT NULL,
    payload BYTEA NOT NULL,
    content_sha256 CHAR(64) NOT NULL,
    binding_sha256 CHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (project_id, run_id, artifact_key),
    FOREIGN KEY (project_id, run_id)
        REFERENCES push_quality_dataset_run_artifact_scopes(project_id, run_id) ON DELETE RESTRICT,
    CONSTRAINT chk_dataset_run_artifact_key_v823 CHECK (
        artifact_key ~ '^(source|normalized/[0-9a-f-]{36}|staging/[0-9a-f-]{36}/[0-9a-f-]{36}|exports/[0-9a-f-]{36}|ephemeral/[0-9a-f-]{36}|semantic/(batches|results)/[0-9a-f-]{36})$'
    ),
    CONSTRAINT chk_dataset_run_artifact_bytes_v823 CHECK (
        octet_length(payload) BETWEEN 1 AND 67108864
        AND content_sha256 = encode(digest(payload, 'sha256'), 'hex')
        AND binding_sha256 ~ '^[0-9a-f]{64}$'
    )
);
CREATE INDEX ix_dataset_run_artifact_age_v823
    ON push_quality_dataset_run_artifacts(created_at, project_id, run_id, artifact_key);

CREATE FUNCTION reject_dataset_run_artifact_rewrite_v823()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Dataset run storage scope and payload identity are immutable' USING ERRCODE='23514';
END;
$$;
CREATE TRIGGER trg_dataset_run_scope_immutable_v823 BEFORE UPDATE OR DELETE
    ON push_quality_dataset_run_artifact_scopes FOR EACH ROW
    EXECUTE FUNCTION reject_dataset_run_artifact_rewrite_v823();
CREATE TRIGGER trg_dataset_run_payload_immutable_v823 BEFORE UPDATE
    ON push_quality_dataset_run_artifacts FOR EACH ROW
    EXECUTE FUNCTION reject_dataset_run_artifact_rewrite_v823();

REVOKE ALL ON TABLE push_quality_dataset_run_artifact_scopes, push_quality_dataset_run_artifacts FROM PUBLIC;
REVOKE ALL ON FUNCTION reject_dataset_run_artifact_rewrite_v823() FROM PUBLIC;
DO $$
DECLARE protected_role TEXT;
BEGIN
    -- Older installations can carry broad V413 default privileges. Restore
    -- the narrow boundary explicitly instead of only adding named grants.
    FOREACH protected_role IN ARRAY ARRAY[
        'qa_runtime','qa_audit_query','qa_audit_retention','qa_audit_retention_operator'
    ] LOOP
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname=protected_role) THEN
            EXECUTE format('REVOKE ALL ON TABLE public.push_quality_dataset_run_artifact_scopes, public.push_quality_dataset_run_artifacts FROM %I',protected_role);
        END IF;
    END LOOP;
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname='qa_runtime') THEN
        GRANT SELECT, INSERT ON TABLE push_quality_dataset_run_artifact_scopes TO qa_runtime;
        GRANT SELECT, INSERT, DELETE ON TABLE push_quality_dataset_run_artifacts TO qa_runtime;
    END IF;
END;
$$;
