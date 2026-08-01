-- User-visible deletion for Push Quality runs.
--
-- Runs remain as audit tombstones so append-only command/state evidence and
-- lineage foreign keys stay valid. Deleted runs are removed from product
-- queries immediately, while their retention deadlines are shortened by the
-- command handler so the existing fenced retention worker purges artifacts.

ALTER TABLE push_evaluation_runs
    ADD COLUMN deleted_at TIMESTAMPTZ,
    ADD COLUMN deleted_by VARCHAR(200),
    ADD CONSTRAINT chk_push_evaluation_runs_user_deletion
        CHECK (
            (deleted_at IS NULL AND deleted_by IS NULL)
            OR
            (
                deleted_at IS NOT NULL
                AND deleted_by IS NOT NULL
                AND btrim(deleted_by) <> ''
                AND length(deleted_by) <= 200
            )
        );

CREATE INDEX idx_push_evaluation_runs_active_history
    ON push_evaluation_runs(project_id, created_at DESC, id DESC)
    WHERE deleted_at IS NULL;

ALTER TABLE push_evaluation_run_commands
    DROP CONSTRAINT chk_push_evaluation_run_commands_type,
    DROP CONSTRAINT chk_push_evaluation_run_commands_semantics,
    ADD CONSTRAINT chk_push_evaluation_run_commands_type
        CHECK (
            command_type IN (
                'CANCEL', 'DELETE', 'DRAFT_EXPIRE', 'TECHNICAL_RETRY'
            )
        ),
    ADD CONSTRAINT chk_push_evaluation_run_commands_semantics
        CHECK (
            (command_type IN ('CANCEL', 'DRAFT_EXPIRE')
                AND result_run_status = 'CANCELLED'
                AND (result_job_status IS NULL
                    OR result_job_status = 'CANCELLED'))
            OR
            (command_type = 'TECHNICAL_RETRY'
                AND previous_run_status = result_run_status
                AND previous_job_status = 'RETRY_WAIT'
                AND result_job_status = 'QUEUED'
                AND checkpoint_row_number IS NOT NULL)
            OR
            (command_type = 'DELETE'
                AND (
                    (
                        previous_run_status IN (
                            'UPLOADED', 'VALIDATING',
                            'EVALUATING', 'AGGREGATING'
                        )
                        AND result_run_status = 'CANCELLED'
                        AND (result_job_status IS NULL
                            OR result_job_status = 'CANCELLED')
                    )
                    OR
                    (
                        previous_run_status IN (
                            'COMPLETED', 'FAILED', 'CANCELLED'
                        )
                        AND result_run_status = previous_run_status
                        AND previous_job_status
                            IS NOT DISTINCT FROM result_job_status
                    )
                ))
        );

COMMENT ON COLUMN push_evaluation_runs.deleted_at IS
    'Database-authoritative time when the run was removed from product views.';
COMMENT ON COLUMN push_evaluation_runs.deleted_by IS
    'Trusted actor that requested user-visible deletion; no source content.';
