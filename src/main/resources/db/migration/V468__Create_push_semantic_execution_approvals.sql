-- Server-authored execution approval created only by an explicit Push Quality command.
-- It contains bindings and bounded capabilities, never source content or recipient data.

ALTER TABLE push_evaluation_runs
    ADD COLUMN input_snapshot_json JSONB;

ALTER TABLE push_evaluation_runs
    ADD CONSTRAINT chk_push_evaluation_runs_input_snapshot_json
        CHECK (
            (status = 'UPLOADED' AND input_snapshot_json IS NULL)
            OR
            (status = 'CANCELLED' AND started_at IS NULL AND input_snapshot_json IS NULL)
            OR
            (started_at IS NOT NULL AND jsonb_typeof(input_snapshot_json) = 'object')
        );

CREATE OR REPLACE FUNCTION guard_push_evaluation_run_snapshot()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.status <> 'UPLOADED' AND (
        NEW.project_id IS DISTINCT FROM OLD.project_id
        OR NEW.owner_id IS DISTINCT FROM OLD.owner_id
        OR NEW.source_sha256 IS DISTINCT FROM OLD.source_sha256
        OR NEW.column_mapping_json IS DISTINCT FROM OLD.column_mapping_json
        OR NEW.input_snapshot_json IS DISTINCT FROM OLD.input_snapshot_json
        OR NEW.profile_id IS DISTINCT FROM OLD.profile_id
        OR NEW.profile_version IS DISTINCT FROM OLD.profile_version
        OR NEW.input_snapshot_hash IS DISTINCT FROM OLD.input_snapshot_hash
        OR NEW.config_fingerprint IS DISTINCT FROM OLD.config_fingerprint
        OR NEW.semantic_approval_id IS DISTINCT FROM OLD.semantic_approval_id
        OR NEW.parent_run_id IS DISTINCT FROM OLD.parent_run_id
        OR NEW.root_run_id IS DISTINCT FROM OLD.root_run_id
        OR NEW.run_type IS DISTINCT FROM OLD.run_type
        OR NEW.changed_origin_row_id IS DISTINCT FROM OLD.changed_origin_row_id
    ) THEN
        RAISE EXCEPTION 'started push evaluation run snapshot is immutable'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;

CREATE TABLE push_semantic_execution_approvals
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    run_id UUID NOT NULL REFERENCES push_evaluation_runs(id) ON DELETE RESTRICT,
    evaluation_subject_type VARCHAR(24) NOT NULL,
    evaluation_subject_id UUID NOT NULL,
    agent_name VARCHAR(160) NOT NULL,
    config_fingerprint VARCHAR(64) NOT NULL,
    permission_code VARCHAR(100) NOT NULL,
    authorized_read_scopes JSONB NOT NULL,
    authorized_write_scopes JSONB NOT NULL,
    status VARCHAR(16) NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ,
    revocation_reason VARCHAR(80),

    CONSTRAINT uq_push_semantic_execution_approval_binding
        UNIQUE (
            project_id, evaluation_subject_type, evaluation_subject_id,
            agent_name, config_fingerprint
        ),
    CONSTRAINT chk_push_semantic_execution_approval_subject
        CHECK (evaluation_subject_type IN ('BATCH_RUN', 'ROW_REVISION')),
    CONSTRAINT chk_push_semantic_execution_approval_agent
        CHECK (agent_name = 'push-message-semantic-evaluator'),
    CONSTRAINT chk_push_semantic_execution_approval_fingerprint
        CHECK (config_fingerprint ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_push_semantic_execution_approval_permission
        CHECK (permission_code = 'PUSHQUALITY_SEMANTIC_EVALUATE'),
    CONSTRAINT chk_push_semantic_execution_approval_scopes
        CHECK (
            authorized_read_scopes = '["PUSHQUALITY_SEMANTIC_BATCH_READ"]'::jsonb
            AND authorized_write_scopes =
                '["PUSHQUALITY_SEMANTIC_STAGE_RESULTS_WRITE"]'::jsonb
        ),
    CONSTRAINT chk_push_semantic_execution_approval_status
        CHECK (status IN ('ACTIVE', 'REVOKED', 'EXPIRED')),
    CONSTRAINT chk_push_semantic_execution_approval_times
        CHECK (
            expires_at > created_at
            AND (revoked_at IS NULL OR revoked_at >= created_at)
            AND (
                (status = 'ACTIVE' AND revoked_at IS NULL AND revocation_reason IS NULL)
                OR
                (status = 'REVOKED' AND revoked_at IS NOT NULL AND revocation_reason IS NOT NULL)
                OR
                (status = 'EXPIRED' AND revoked_at IS NULL)
            )
        ),
    CONSTRAINT chk_push_semantic_execution_approval_batch_binding
        CHECK (
            evaluation_subject_type <> 'BATCH_RUN'
            OR evaluation_subject_id = run_id
        )
);

ALTER TABLE push_evaluation_runs
    ADD CONSTRAINT fk_push_evaluation_runs_semantic_approval
        FOREIGN KEY (semantic_approval_id)
        REFERENCES push_semantic_execution_approvals(id)
        ON DELETE RESTRICT
        DEFERRABLE INITIALLY DEFERRED;

CREATE INDEX idx_push_semantic_execution_approvals_guard
    ON push_semantic_execution_approvals(
        project_id, run_id, evaluation_subject_type, evaluation_subject_id,
        agent_name, status, expires_at
    );

CREATE OR REPLACE FUNCTION guard_push_semantic_execution_approval_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'push semantic execution approvals cannot be deleted directly'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id
        OR NEW.project_id IS DISTINCT FROM OLD.project_id
        OR NEW.run_id IS DISTINCT FROM OLD.run_id
        OR NEW.evaluation_subject_type IS DISTINCT FROM OLD.evaluation_subject_type
        OR NEW.evaluation_subject_id IS DISTINCT FROM OLD.evaluation_subject_id
        OR NEW.agent_name IS DISTINCT FROM OLD.agent_name
        OR NEW.config_fingerprint IS DISTINCT FROM OLD.config_fingerprint
        OR NEW.permission_code IS DISTINCT FROM OLD.permission_code
        OR NEW.authorized_read_scopes IS DISTINCT FROM OLD.authorized_read_scopes
        OR NEW.authorized_write_scopes IS DISTINCT FROM OLD.authorized_write_scopes
        OR NEW.created_by IS DISTINCT FROM OLD.created_by
        OR NEW.created_at IS DISTINCT FROM OLD.created_at
        OR NEW.expires_at IS DISTINCT FROM OLD.expires_at
        OR NOT (
            (OLD.status = NEW.status
                AND OLD.revoked_at IS NOT DISTINCT FROM NEW.revoked_at
                AND OLD.revocation_reason IS NOT DISTINCT FROM NEW.revocation_reason)
            OR
            (OLD.status = 'ACTIVE'
                AND NEW.status IN ('REVOKED', 'EXPIRED'))
        )
    THEN
        RAISE EXCEPTION 'push semantic execution approval binding is immutable'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;

CREATE TRIGGER trg_push_semantic_execution_approvals_immutable
    BEFORE UPDATE OR DELETE ON push_semantic_execution_approvals
    FOR EACH ROW
    EXECUTE FUNCTION guard_push_semantic_execution_approval_mutation();

REVOKE ALL ON TABLE push_semantic_execution_approvals FROM PUBLIC;

DO $push_semantic_approval_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT ON TABLE push_semantic_execution_approvals TO qa_runtime;
        GRANT UPDATE (status, revoked_at, revocation_reason)
            ON TABLE push_semantic_execution_approvals
            TO qa_runtime;
    END IF;
END
$push_semantic_approval_acl$;

COMMENT ON TABLE push_semantic_execution_approvals IS
    'Execution-scoped server authority created only by explicit start/re-evaluation commands.';
COMMENT ON COLUMN push_semantic_execution_approvals.authorized_write_scopes IS
    'Intentionally excludes domain finding-write scope; the semantic agent may write stage results only.';
