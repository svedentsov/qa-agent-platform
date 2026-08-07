-- Immutable runtime context owned by a configured evaluator family.
-- V4 runs write here; V1--V3 tables remain read-only compatibility sources
-- until the retirement gate has proved they have no operational consumers.

SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

CREATE TABLE push_evaluator_run_context_snapshots
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    run_id UUID NOT NULL,
    evaluator_family VARCHAR(80) NOT NULL,
    schema_version VARCHAR(80) NOT NULL,
    locale VARCHAR(35) NOT NULL,
    payload_json JSONB NOT NULL,
    snapshot_digest VARCHAR(64) NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_evaluator_run_context_scope
        UNIQUE (project_id, run_id, evaluator_family),
    CONSTRAINT uq_push_evaluator_run_context_identity
        UNIQUE (id, project_id, run_id, evaluator_family),
    CONSTRAINT fk_push_evaluator_run_context_scope
        FOREIGN KEY (project_id, run_id)
        REFERENCES push_evaluation_runs(project_id, id)
        ON DELETE RESTRICT,
    CONSTRAINT chk_push_evaluator_run_context_family
        CHECK (evaluator_family ~ '^[A-Z][A-Z0-9_]{1,78}$'),
    CONSTRAINT chk_push_evaluator_run_context_schema
        CHECK (
            schema_version = 'push-tone-of-voice-context-v1'
            AND payload_json ->> 'schemaVersion' = schema_version
        ),
    CONSTRAINT chk_push_evaluator_run_context_locale
        CHECK (
            locale ~ '^(und|[A-Za-z]{2,8}(-[A-Za-z0-9]{1,8})*)$'
            AND payload_json ->> 'locale' = locale
        ),
    CONSTRAINT chk_push_evaluator_run_context_binding
        CHECK (
            payload_json ->> 'id' = id::TEXT
            AND payload_json ->> 'projectId' = project_id::TEXT
            AND payload_json ->> 'runId' = run_id::TEXT
            AND payload_json ->> 'snapshotDigest' = snapshot_digest
            AND payload_json ->> 'createdBy' = created_by
        ),
    CONSTRAINT chk_push_evaluator_run_context_payload
        CHECK (
            jsonb_typeof(payload_json) = 'object'
            AND jsonb_typeof(payload_json -> 'facts') = 'array'
            AND jsonb_typeof(payload_json -> 'localeProvenance') = 'object'
            AND payload_json #>> '{localeProvenance,source}' IS NOT NULL
            AND payload_json #>> '{localeProvenance,sourceField}' IS NOT NULL
            AND payload_json #>> '{localeProvenance,sourceVersion}' IS NOT NULL
            AND payload_json #>> '{localeProvenance,sourceDigest}' IS NOT NULL
            AND payload_json #>> '{localeProvenance,actorId}' IS NOT NULL
            AND payload_json #>> '{localeProvenance,capturedAt}' IS NOT NULL
            AND jsonb_array_length(payload_json -> 'facts') = 9
            AND pg_column_size(payload_json) <= 262144
        ),
    CONSTRAINT chk_push_evaluator_run_context_digest
        CHECK (snapshot_digest ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_push_evaluator_run_context_actor
        CHECK (btrim(created_by) <> '')
);

CREATE TABLE push_evaluator_row_context_snapshots
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    run_id UUID NOT NULL,
    row_id UUID NOT NULL,
    evaluator_family VARCHAR(80) NOT NULL,
    schema_version VARCHAR(80) NOT NULL,
    payload_json JSONB NOT NULL,
    snapshot_digest VARCHAR(64) NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_evaluator_row_context_scope
        UNIQUE (project_id, run_id, row_id, evaluator_family),
    CONSTRAINT uq_push_evaluator_row_context_identity
        UNIQUE (id, project_id, run_id, row_id, evaluator_family),
    CONSTRAINT fk_push_evaluator_row_context_scope
        FOREIGN KEY (project_id, run_id, row_id)
        REFERENCES push_evaluation_rows(project_id, run_id, id)
        ON DELETE RESTRICT,
    CONSTRAINT chk_push_evaluator_row_context_family
        CHECK (evaluator_family ~ '^[A-Z][A-Z0-9_]{1,78}$'),
    CONSTRAINT chk_push_evaluator_row_context_schema
        CHECK (
            schema_version = 'push-tone-of-voice-context-v1'
            AND payload_json ->> 'schemaVersion' = schema_version
        ),
    CONSTRAINT chk_push_evaluator_row_context_binding
        CHECK (
            payload_json ->> 'id' = id::TEXT
            AND payload_json ->> 'projectId' = project_id::TEXT
            AND payload_json ->> 'runId' = run_id::TEXT
            AND payload_json ->> 'rowId' = row_id::TEXT
            AND payload_json ->> 'snapshotDigest' = snapshot_digest
            AND payload_json ->> 'createdBy' = created_by
        ),
    CONSTRAINT chk_push_evaluator_row_context_payload
        CHECK (
            jsonb_typeof(payload_json) = 'object'
            AND jsonb_typeof(payload_json -> 'facts') = 'array'
            AND jsonb_array_length(payload_json -> 'facts') BETWEEN 1 AND 9
            AND pg_column_size(payload_json) <= 262144
        ),
    CONSTRAINT chk_push_evaluator_row_context_digest
        CHECK (snapshot_digest ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_push_evaluator_row_context_actor
        CHECK (btrim(created_by) <> '')
);

CREATE INDEX idx_push_evaluator_row_context_run
    ON push_evaluator_row_context_snapshots(
        project_id, run_id, row_id, evaluator_family
    );

CREATE OR REPLACE FUNCTION protect_push_evaluator_context_snapshot()
RETURNS trigger
LANGUAGE plpgsql
AS $protect_push_evaluator_context_snapshot$
BEGIN
    RAISE EXCEPTION 'Evaluator context snapshots are immutable'
        USING ERRCODE = '55000';
END
$protect_push_evaluator_context_snapshot$;

CREATE TRIGGER trg_push_evaluator_run_context_immutable
    BEFORE UPDATE OR DELETE ON push_evaluator_run_context_snapshots
    FOR EACH ROW
    EXECUTE FUNCTION protect_push_evaluator_context_snapshot();

CREATE TRIGGER trg_push_evaluator_row_context_immutable
    BEFORE UPDATE OR DELETE ON push_evaluator_row_context_snapshots
    FOR EACH ROW
    EXECUTE FUNCTION protect_push_evaluator_context_snapshot();

REVOKE ALL ON TABLE push_evaluator_run_context_snapshots FROM PUBLIC;
REVOKE ALL ON TABLE push_evaluator_row_context_snapshots FROM PUBLIC;

DO $push_evaluator_context_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT
            ON TABLE push_evaluator_run_context_snapshots TO qa_runtime;
        GRANT SELECT, INSERT
            ON TABLE push_evaluator_row_context_snapshots TO qa_runtime;
    END IF;
END
$push_evaluator_context_acl$;

COMMENT ON TABLE push_evaluator_run_context_snapshots IS
    'Immutable actual context scoped to one V4 evaluator family and run.';
COMMENT ON TABLE push_evaluator_row_context_snapshots IS
    'Immutable actual row override scoped to one V4 evaluator family and run.';
