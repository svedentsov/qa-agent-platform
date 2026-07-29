-- Durable Push Quality run commands and strict queue lease hygiene.
--
-- The command ledger is deliberately append-only. It stores only bounded command
-- metadata and the result coordinates needed for an exact idempotent replay; source
-- content, recipient identifiers and raw idempotency keys are prohibited.

UPDATE push_evaluation_jobs
   SET lease_owner = NULL,
       lease_token = NULL,
       lease_expires_at = NULL
 WHERE status <> 'CLAIMED'
   AND (
       lease_owner IS NOT NULL
       OR lease_token IS NOT NULL
       OR lease_expires_at IS NOT NULL
   );

ALTER TABLE push_evaluation_jobs
    DROP CONSTRAINT chk_push_evaluation_jobs_lease;

ALTER TABLE push_evaluation_jobs
    ADD CONSTRAINT chk_push_evaluation_jobs_lease
        CHECK (
            (status = 'CLAIMED'
                AND lease_owner IS NOT NULL
                AND lease_token IS NOT NULL
                AND lease_expires_at IS NOT NULL)
            OR
            (status <> 'CLAIMED'
                AND lease_owner IS NULL
                AND lease_token IS NULL
                AND lease_expires_at IS NULL)
        );

CREATE UNIQUE INDEX uq_push_evaluation_runs_project_identity
    ON push_evaluation_runs(project_id, id);

CREATE TABLE push_evaluation_run_commands
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    run_id UUID NOT NULL,
    command_type VARCHAR(32) NOT NULL,
    idempotency_key_hash VARCHAR(64) NOT NULL,
    actor_id VARCHAR(255) NOT NULL,
    reason_code VARCHAR(80) NOT NULL,
    previous_run_status VARCHAR(24) NOT NULL,
    result_run_status VARCHAR(24) NOT NULL,
    previous_job_status VARCHAR(24),
    result_job_status VARCHAR(24),
    checkpoint_row_number INTEGER,
    occurred_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT fk_push_evaluation_run_commands_scope
        FOREIGN KEY (project_id, run_id)
        REFERENCES push_evaluation_runs(project_id, id)
        ON DELETE RESTRICT,
    CONSTRAINT uq_push_evaluation_run_commands_idempotency
        UNIQUE (project_id, run_id, command_type, idempotency_key_hash),
    CONSTRAINT chk_push_evaluation_run_commands_type
        CHECK (command_type IN ('CANCEL', 'DRAFT_EXPIRE', 'TECHNICAL_RETRY')),
    CONSTRAINT chk_push_evaluation_run_commands_hash
        CHECK (idempotency_key_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_push_evaluation_run_commands_actor
        CHECK (btrim(actor_id) <> '' AND length(actor_id) <= 200),
    CONSTRAINT chk_push_evaluation_run_commands_reason
        CHECK (reason_code ~ '^[A-Z][A-Z0-9_]{0,79}$'),
    CONSTRAINT chk_push_evaluation_run_commands_run_status
        CHECK (
            previous_run_status IN (
                'UPLOADED', 'VALIDATING', 'EVALUATING', 'AGGREGATING',
                'COMPLETED', 'FAILED', 'CANCELLED'
            )
            AND result_run_status IN (
                'UPLOADED', 'VALIDATING', 'EVALUATING', 'AGGREGATING',
                'COMPLETED', 'FAILED', 'CANCELLED'
            )
        ),
    CONSTRAINT chk_push_evaluation_run_commands_job_status
        CHECK (
            (previous_job_status IS NULL AND result_job_status IS NULL
                AND checkpoint_row_number IS NULL)
            OR
            (
                previous_job_status IS NOT NULL
                AND result_job_status IS NOT NULL
                AND checkpoint_row_number IS NOT NULL
                AND previous_job_status IN (
                    'QUEUED', 'CLAIMED', 'RETRY_WAIT',
                    'COMPLETED', 'FAILED', 'CANCELLED'
                )
                AND result_job_status IN (
                    'QUEUED', 'CLAIMED', 'RETRY_WAIT',
                    'COMPLETED', 'FAILED', 'CANCELLED'
                )
                AND checkpoint_row_number >= 0
            )
        ),
    CONSTRAINT chk_push_evaluation_run_commands_semantics
        CHECK (
            (command_type IN ('CANCEL', 'DRAFT_EXPIRE')
                AND result_run_status = 'CANCELLED'
                AND (result_job_status IS NULL OR result_job_status = 'CANCELLED'))
            OR
            (command_type = 'TECHNICAL_RETRY'
                AND previous_run_status = result_run_status
                AND previous_job_status = 'RETRY_WAIT'
                AND result_job_status = 'QUEUED'
                AND checkpoint_row_number IS NOT NULL)
        )
);

CREATE INDEX idx_push_evaluation_run_commands_timeline
    ON push_evaluation_run_commands(project_id, run_id, occurred_at, id);

CREATE TRIGGER trg_push_evaluation_run_commands_append_only
    BEFORE UPDATE OR DELETE ON push_evaluation_run_commands
    FOR EACH ROW
    EXECUTE FUNCTION reject_pushquality_append_only_mutation();

REVOKE ALL ON TABLE push_evaluation_run_commands FROM PUBLIC;

DO $pushquality_run_command_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT ON TABLE push_evaluation_run_commands TO qa_runtime;
    END IF;
END
$pushquality_run_command_acl$;

COMMENT ON TABLE push_evaluation_run_commands IS
    'Append-only idempotency and result ledger for bounded Push Quality run commands.';
COMMENT ON COLUMN push_evaluation_run_commands.idempotency_key_hash IS
    'Lowercase SHA-256 only; raw idempotency keys are never persisted.';
