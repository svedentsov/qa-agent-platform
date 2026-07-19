CREATE TABLE audit_export_jobs (
    job_id                  UUID PRIMARY KEY,
    requester_id            VARCHAR(200) NOT NULL,
    scope_snapshot          JSONB NOT NULL,
    scope_hash              CHAR(64) NOT NULL,
    filter_snapshot         JSONB NOT NULL,
    filter_hash             CHAR(64) NOT NULL,
    snapshot_at             TIMESTAMPTZ NOT NULL,
    export_format           VARCHAR(8) NOT NULL,
    export_timezone         VARCHAR(80) NOT NULL,
    status                  VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    row_count               INTEGER NOT NULL DEFAULT 0,
    byte_count              BIGINT NOT NULL DEFAULT 0,
    artifact_ref            VARCHAR(80),
    artifact_digest         CHAR(64),
    download_token_hash     CHAR(64) NOT NULL,
    download_count          INTEGER NOT NULL DEFAULT 0,
    failure_code            VARCHAR(120),
    lease_owner             VARCHAR(120),
    lease_until             TIMESTAMPTZ,
    created_at              TIMESTAMPTZ NOT NULL,
    started_at              TIMESTAMPTZ,
    completed_at            TIMESTAMPTZ,
    expires_at              TIMESTAMPTZ NOT NULL,
    updated_at              TIMESTAMPTZ NOT NULL,

    CONSTRAINT ck_audit_export_scope_json CHECK (jsonb_typeof(scope_snapshot) = 'object'),
    CONSTRAINT ck_audit_export_filter_json CHECK (jsonb_typeof(filter_snapshot) = 'object'),
    CONSTRAINT ck_audit_export_scope_hash CHECK (scope_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_audit_export_filter_hash CHECK (filter_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_audit_export_token_hash CHECK (download_token_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_audit_export_digest CHECK (
        artifact_digest IS NULL OR artifact_digest ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT ck_audit_export_format CHECK (export_format IN ('CSV', 'JSON')),
    CONSTRAINT ck_audit_export_status CHECK (status IN (
        'PENDING', 'PROCESSING', 'COMPLETED', 'FAILED', 'CANCELLED', 'EXPIRED', 'DOWNLOADED'
    )),
    CONSTRAINT ck_audit_export_counts CHECK (
        row_count >= 0 AND byte_count >= 0 AND download_count BETWEEN 0 AND 1
    ),
    CONSTRAINT ck_audit_export_artifact_ref CHECK (
        artifact_ref IS NULL OR artifact_ref ~ '^[0-9a-f-]{36}\.audx$'
    ),
    CONSTRAINT ck_audit_export_time_order CHECK (
        created_at <= expires_at AND snapshot_at <= created_at
    ),
    CONSTRAINT ck_audit_export_lease CHECK (
        (status = 'PROCESSING' AND lease_owner IS NOT NULL AND lease_until IS NOT NULL)
        OR status <> 'PROCESSING'
    ),
    CONSTRAINT ck_audit_export_completed_artifact CHECK (
        status NOT IN ('COMPLETED', 'DOWNLOADED')
        OR (artifact_ref IS NOT NULL AND artifact_digest IS NOT NULL AND completed_at IS NOT NULL)
    )
);

CREATE INDEX ix_audit_export_claimable
    ON audit_export_jobs (created_at, job_id)
    WHERE status IN ('PENDING', 'PROCESSING');
CREATE INDEX ix_audit_export_requester
    ON audit_export_jobs (requester_id, created_at DESC, job_id DESC);
CREATE INDEX ix_audit_export_expiry
    ON audit_export_jobs (expires_at, job_id)
    WHERE status IN ('PENDING', 'PROCESSING', 'COMPLETED');
CREATE INDEX ix_audit_export_terminal_cleanup
    ON audit_export_jobs (updated_at, job_id)
    WHERE status IN ('FAILED', 'CANCELLED', 'EXPIRED', 'DOWNLOADED');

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
        OR (OLD.status = 'COMPLETED' AND NEW.status IN ('DOWNLOADED', 'EXPIRED', 'FAILED'))
    ) THEN
        RAISE EXCEPTION 'Invalid Audit export status transition % -> %', OLD.status, NEW.status
            USING ERRCODE = '55000';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_audit_export_jobs_guard
BEFORE UPDATE ON audit_export_jobs
FOR EACH ROW EXECUTE FUNCTION audit_guard_export_job_update();

DO $audit_export_privileges$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE audit_export_jobs TO qa_runtime;
        REVOKE TRUNCATE ON TABLE audit_export_jobs FROM qa_runtime;
    END IF;

    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_audit_query') THEN
        REVOKE ALL ON TABLE audit_export_jobs FROM qa_audit_query;
    END IF;

    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_audit_retention') THEN
        REVOKE ALL ON TABLE audit_export_jobs FROM qa_audit_retention;
    END IF;
END;
$audit_export_privileges$;

COMMENT ON TABLE audit_export_jobs IS
    'Temporary asynchronous Audit exports. Authorization/filter snapshots are immutable; only token hashes and encrypted artifact references are stored.';
COMMENT ON COLUMN audit_export_jobs.download_token_hash IS
    'SHA-256 of the one-time bearer value. The plaintext token must never be persisted or logged.';
