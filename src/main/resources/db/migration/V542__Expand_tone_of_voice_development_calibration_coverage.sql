-- Cover every executable semantic Tone of Voice rule in the cheap
-- DEVELOPMENT preflight. FULL held-out calibration remains exactly 360
-- observations and all terminal/fencing constraints remain unchanged.

ALTER TABLE push_tov_calibration_jobs
    DROP CONSTRAINT chk_push_tov_calibration_job_frozen_work;

ALTER TABLE push_tov_calibration_jobs
    ADD CONSTRAINT chk_push_tov_calibration_job_frozen_work
        CHECK (
            (job_kind = 'DEVELOPMENT' AND total_count = 24)
            OR (
                job_kind = 'DEVELOPMENT'
                AND total_count = 20
                AND completed_count = 20
                AND status = 'COMPLETED'
                AND completed_at IS NOT NULL
            )
            OR (job_kind = 'FULL' AND total_count = 360)
        );
