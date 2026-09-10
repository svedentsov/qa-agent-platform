-- Golden dataset values and their immutable import payloads are canonical
-- database data. Runtime code must not depend on host filesystem files.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

CREATE TABLE push_quality_dataset_artifacts (
    project_id UUID NOT NULL
        REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    artifact_kind VARCHAR(48) NOT NULL,
    scope_id UUID NOT NULL,
    artifact_id UUID NOT NULL,
    payload BYTEA NOT NULL,
    content_sha256 CHAR(64) NOT NULL,
    content_length BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (project_id, artifact_kind, scope_id, artifact_id),
    CONSTRAINT chk_push_quality_dataset_artifact_kind_v813 CHECK (
        artifact_kind IN (
            'GOLDEN_PROGRAM_SOURCE',
            'GOLDEN_DATASET_IMPORT',
            'GOLDEN_DATASET_SOURCE',
            'GOLDEN_EXECUTION_CANDIDATE'
        )
    ),
    CONSTRAINT chk_push_quality_dataset_artifact_payload_v813 CHECK (
        octet_length(payload) > 0
        AND content_sha256 ~ '^[0-9a-f]{64}$'
        AND content_sha256 = encode(digest(payload, 'sha256'), 'hex')
        AND content_length = octet_length(payload)
    )
);

CREATE INDEX ix_push_quality_dataset_artifacts_scope_v813
    ON push_quality_dataset_artifacts(
        project_id, scope_id, artifact_kind, created_at, artifact_id
    );

REVOKE ALL ON TABLE push_quality_dataset_artifacts FROM PUBLIC;

DO $push_quality_dataset_artifacts_acl$
DECLARE protected_role TEXT;
BEGIN
    FOREACH protected_role IN ARRAY ARRAY[
        'qa_runtime', 'qa_audit_query', 'qa_audit_retention',
        'qa_audit_retention_operator'
    ] LOOP
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = protected_role) THEN
            EXECUTE format(
                'REVOKE ALL ON TABLE public.push_quality_dataset_artifacts FROM %I',
                protected_role
            );
        END IF;
    END LOOP;
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT, DELETE
            ON TABLE push_quality_dataset_artifacts TO qa_runtime;
    END IF;
END;
$push_quality_dataset_artifacts_acl$;

COMMENT ON TABLE push_quality_dataset_artifacts IS
    'Canonical PostgreSQL payload store for Golden datasets; runtime filesystem storage is forbidden.';
