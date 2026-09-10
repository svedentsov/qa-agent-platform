-- Operator checkpoints, blind-review requests/results and source provenance
-- belong to PostgreSQL too. No filesystem fallback or export-on-read exists.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

CREATE TABLE push_quality_golden_operator_artifact_versions (
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    program_id UUID NOT NULL,
    artifact_key VARCHAR(1024) NOT NULL,
    revision BIGINT NOT NULL CHECK (revision > 0),
    payload BYTEA NOT NULL,
    payload_sha256 CHAR(64) NOT NULL,
    content_type VARCHAR(100) NOT NULL,
    pipeline_run_id UUID REFERENCES push_quality_golden_pipeline_runs(id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (project_id, program_id, artifact_key, revision),
    FOREIGN KEY (program_id, project_id)
        REFERENCES push_quality_golden_programs(id, project_id) ON DELETE RESTRICT,
    CONSTRAINT chk_golden_operator_artifact_key_v819 CHECK (
        artifact_key <> '' AND artifact_key !~ '(^/|\\|(^|/)\.\.(/|$))'
    ),
    CONSTRAINT chk_golden_operator_artifact_payload_v819 CHECK (
        octet_length(payload) <= 67108864
        AND payload_sha256 ~ '^[0-9a-f]{64}$'
        AND payload_sha256 = encode(digest(payload, 'sha256'), 'hex')
    )
);

CREATE TABLE push_quality_golden_operator_artifact_heads (
    project_id UUID NOT NULL,
    program_id UUID NOT NULL,
    artifact_key VARCHAR(1024) NOT NULL,
    revision BIGINT NOT NULL,
    PRIMARY KEY (project_id, program_id, artifact_key),
    FOREIGN KEY (project_id, program_id, artifact_key, revision)
        REFERENCES push_quality_golden_operator_artifact_versions(
            project_id, program_id, artifact_key, revision
        ) ON DELETE RESTRICT
);

CREATE FUNCTION push_quality_golden_operator_artifact_immutable_v819()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Golden operator artifact versions are immutable';
END;
$$;

CREATE TRIGGER trg_golden_operator_artifact_immutable_v819
BEFORE UPDATE OR DELETE ON push_quality_golden_operator_artifact_versions
FOR EACH ROW EXECUTE FUNCTION push_quality_golden_operator_artifact_immutable_v819();

REVOKE ALL ON push_quality_golden_operator_artifact_versions,
    push_quality_golden_operator_artifact_heads FROM PUBLIC;
DO $acl$
DECLARE protected_role TEXT;
BEGIN
    FOREACH protected_role IN ARRAY ARRAY[
        'qa_runtime', 'qa_audit_query', 'qa_audit_retention',
        'qa_audit_retention_operator'
    ] LOOP
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = protected_role) THEN
            EXECUTE format('REVOKE ALL ON public.push_quality_golden_operator_artifact_versions, public.push_quality_golden_operator_artifact_heads FROM %I', protected_role);
        END IF;
    END LOOP;
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT ON push_quality_golden_operator_artifact_versions TO qa_runtime;
        GRANT SELECT, INSERT, UPDATE ON push_quality_golden_operator_artifact_heads TO qa_runtime;
    END IF;
END;
$acl$;

COMMENT ON TABLE push_quality_golden_operator_artifact_versions IS
    'DB-only durable Golden operator data: immutable revisions; keys are logical identifiers, never filesystem locations.';
