-- Complete the evaluator-owned queue constraints for installations that had
-- an earlier V549 applied before evaluator ownership was finalized.
-- Built-in evaluator versions are resolved by the worker and are not required
-- to have a row in the prompt-version table, so the generic prompt FK cannot
-- be retained for evaluator-owned jobs.

ALTER TABLE push_tov_calibration_jobs
    DROP CONSTRAINT IF EXISTS fk_push_tov_calibration_job_evaluator_version,
    DROP CONSTRAINT IF EXISTS chk_push_tov_calibration_job_frozen_work;

ALTER TABLE push_tov_calibration_jobs
    ADD CONSTRAINT chk_push_tov_calibration_job_frozen_work
        CHECK (
            (evaluator_code IS NULL AND job_kind = 'DEVELOPMENT'
                AND total_count = 24)
            OR (evaluator_code IS NULL AND job_kind = 'DEVELOPMENT'
                AND total_count = 20
                AND completed_count = 20
                AND status = 'COMPLETED'
                AND completed_at IS NOT NULL)
            OR (evaluator_code IS NULL AND job_kind = 'FULL'
                AND total_count = 360)
            OR (evaluator_code IS NOT NULL AND job_kind = 'FULL'
                AND total_count >= 3
                AND mod(total_count, 3) = 0)
        );

CREATE UNIQUE INDEX IF NOT EXISTS uq_push_tov_calibration_jobs_active_evaluator
    ON push_tov_calibration_jobs (
        project_id, evaluator_code, evaluator_version_id, job_kind
    )
    WHERE evaluator_code IS NOT NULL
        AND status IN ('QUEUED', 'RUNNING');
