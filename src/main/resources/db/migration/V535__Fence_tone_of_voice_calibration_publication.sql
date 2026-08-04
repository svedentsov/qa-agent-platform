-- Every report produced by the durable calibration queue is linked to its
-- source FULL job. Legacy/offline reports remain nullable, while the runtime
-- completion path writes the link and terminal job state in one SQL command.
ALTER TABLE push_tov_calibration_reports
    ADD COLUMN source_job_id UUID;

ALTER TABLE push_tov_calibration_reports
    ADD CONSTRAINT fk_push_tov_calibration_report_source_job
        FOREIGN KEY (source_job_id)
        REFERENCES push_tov_calibration_jobs(id)
        ON DELETE RESTRICT,
    ADD CONSTRAINT uq_push_tov_calibration_report_source_job
        UNIQUE (source_job_id);

COMMENT ON COLUMN push_tov_calibration_reports.source_job_id IS
    'Source FULL calibration job; runtime publication and job completion are one lease-fenced atomic write.';
