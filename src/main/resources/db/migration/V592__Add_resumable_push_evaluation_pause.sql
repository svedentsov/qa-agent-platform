-- Cooperative pause/resume for long Push Quality evaluation runs.
-- A claimed worker keeps its lease while finishing the current row. The
-- pause request becomes PAUSED only after that row checkpoint is durable.

ALTER TABLE push_evaluation_jobs
    ADD COLUMN pause_requested_at TIMESTAMPTZ;

ALTER TABLE push_evaluation_jobs
    DROP CONSTRAINT chk_push_evaluation_jobs_status,
    DROP CONSTRAINT chk_push_evaluation_jobs_lease,
    ADD CONSTRAINT chk_push_evaluation_jobs_status
        CHECK (
            status IN (
                'QUEUED', 'CLAIMED', 'RETRY_WAIT', 'PAUSED',
                'COMPLETED', 'FAILED', 'CANCELLED'
            )
        ),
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
        ),
    ADD CONSTRAINT chk_push_evaluation_jobs_pause
        CHECK (
            (status = 'PAUSED' AND pause_requested_at IS NOT NULL)
            OR status = 'CLAIMED'
            OR (status NOT IN ('CLAIMED', 'PAUSED')
                AND pause_requested_at IS NULL)
        );

ALTER TABLE push_evaluation_run_commands
    DROP CONSTRAINT chk_push_evaluation_run_commands_job_status,
    ADD CONSTRAINT chk_push_evaluation_run_commands_job_status
        CHECK (
            (previous_job_status IS NULL AND result_job_status IS NULL
                AND checkpoint_row_number IS NULL)
            OR
            (
                previous_job_status IS NOT NULL
                AND result_job_status IS NOT NULL
                AND checkpoint_row_number IS NOT NULL
                AND previous_job_status IN (
                    'QUEUED', 'CLAIMED', 'RETRY_WAIT', 'PAUSED',
                    'COMPLETED', 'FAILED', 'CANCELLED'
                )
                AND result_job_status IN (
                    'QUEUED', 'CLAIMED', 'RETRY_WAIT', 'PAUSED',
                    'COMPLETED', 'FAILED', 'CANCELLED'
                )
                AND checkpoint_row_number >= 0
            )
        );

COMMENT ON COLUMN push_evaluation_jobs.pause_requested_at IS
    'Durable cooperative pause request. A claimed worker stops only after its current row checkpoint.';
