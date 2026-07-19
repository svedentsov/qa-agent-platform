ALTER TABLE audit_export_jobs
    ADD COLUMN artifact_cleanup_pending BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN artifact_cleaned_at TIMESTAMPTZ;

-- V419 could already have committed a terminal transition before the process
-- deleted its deterministic encrypted artifact. Treat all such rows as repair
-- candidates; deleteIfExists makes the repair idempotent.
UPDATE audit_export_jobs
   SET artifact_cleanup_pending = TRUE
 WHERE status IN ('FAILED', 'CANCELLED', 'EXPIRED', 'DOWNLOADED');

ALTER TABLE audit_export_jobs
    ADD CONSTRAINT ck_audit_export_cleanup_state CHECK (
        NOT artifact_cleanup_pending
        OR status IN ('FAILED', 'CANCELLED', 'EXPIRED', 'DOWNLOADED')
    );

CREATE INDEX ix_audit_export_artifact_cleanup
    ON audit_export_jobs (updated_at, job_id)
    WHERE artifact_cleanup_pending = TRUE;

CREATE OR REPLACE FUNCTION audit_guard_export_job_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF ROW(
        NEW.job_id, NEW.requester_id, NEW.scope_snapshot, NEW.scope_hash,
        NEW.filter_snapshot, NEW.filter_hash, NEW.snapshot_at,
        NEW.export_format, NEW.export_timezone, NEW.download_token_hash,
        NEW.created_at, NEW.expires_at
    ) IS DISTINCT FROM ROW(
        OLD.job_id, OLD.requester_id, OLD.scope_snapshot, OLD.scope_hash,
        OLD.filter_snapshot, OLD.filter_hash, OLD.snapshot_at,
        OLD.export_format, OLD.export_timezone, OLD.download_token_hash,
        OLD.created_at, OLD.expires_at
    ) THEN
        RAISE EXCEPTION 'Audit export authorization, filter and snapshot are immutable'
            USING ERRCODE = '55000';
    END IF;

    IF OLD.status <> NEW.status AND NOT (
           (OLD.status = 'PENDING' AND NEW.status IN ('PROCESSING', 'FAILED', 'CANCELLED', 'EXPIRED'))
        OR (OLD.status = 'PROCESSING' AND NEW.status IN ('COMPLETED', 'FAILED', 'CANCELLED', 'EXPIRED'))
        OR (OLD.status = 'COMPLETED' AND NEW.status IN ('DOWNLOADED', 'EXPIRED'))
    ) THEN
        RAISE EXCEPTION 'Invalid Audit export status transition % -> %', OLD.status, NEW.status
            USING ERRCODE = '55000';
    END IF;

    IF OLD.status <> NEW.status
       AND NEW.status IN ('FAILED', 'CANCELLED', 'EXPIRED', 'DOWNLOADED')
       AND NOT NEW.artifact_cleanup_pending THEN
        RAISE EXCEPTION 'Terminal Audit export transition must schedule artifact cleanup'
            USING ERRCODE = '55000';
    END IF;

    IF OLD.artifact_cleanup_pending AND NOT NEW.artifact_cleanup_pending
       AND NEW.artifact_cleaned_at IS NULL THEN
        RAISE EXCEPTION 'Audit export cleanup completion requires a timestamp'
            USING ERRCODE = '55000';
    END IF;

    RETURN NEW;
END;
$$;

COMMENT ON COLUMN audit_export_jobs.artifact_cleanup_pending IS
    'Crash-safe filesystem cleanup ledger. Rows remain ineligible for metadata purge until repair clears this flag.';
COMMENT ON COLUMN audit_export_jobs.artifact_cleaned_at IS
    'Most recent successful idempotent deletion/recheck of the deterministic encrypted artifact.';
