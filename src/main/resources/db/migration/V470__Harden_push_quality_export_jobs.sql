-- Durable, fenced export-job lifecycle and bounded logical manifest metadata.

ALTER TABLE push_evaluation_exports
    ADD COLUMN row_count INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN artifact_bytes BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN manifest_metadata_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    ADD COLUMN attempt_count INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    ADD COLUMN lease_owner VARCHAR(160),
    ADD COLUMN lease_token UUID,
    ADD COLUMN lease_expires_at TIMESTAMPTZ,
    ADD COLUMN updated_at TIMESTAMPTZ NOT NULL DEFAULT now();

ALTER TABLE push_evaluation_exports
    DROP CONSTRAINT chk_push_evaluation_exports_terminal,
    DROP CONSTRAINT chk_push_evaluation_exports_timestamps,
    ADD CONSTRAINT chk_push_evaluation_exports_counts
        CHECK (row_count >= 0 AND artifact_bytes >= 0 AND attempt_count >= 0),
    ADD CONSTRAINT chk_push_evaluation_exports_manifest
        CHECK (jsonb_typeof(manifest_metadata_json) = 'object'),
    ADD CONSTRAINT chk_push_evaluation_exports_lease
        CHECK (
            (status = 'RUNNING'
                AND lease_owner IS NOT NULL
                AND lease_token IS NOT NULL
                AND lease_expires_at IS NOT NULL)
            OR
            (status <> 'RUNNING'
                AND lease_owner IS NULL
                AND lease_token IS NULL
                AND lease_expires_at IS NULL)
        ),
    ADD CONSTRAINT chk_push_evaluation_exports_terminal
        CHECK (
            (status = 'COMPLETED'
                AND completed_at IS NOT NULL
                AND expires_at IS NOT NULL
                AND artifact_locator IS NOT NULL
                AND artifact_sha256 IS NOT NULL
                AND report_fingerprint IS NOT NULL
                AND download_token_hash IS NOT NULL
                AND row_count > 0
                AND artifact_bytes > 0)
            OR status <> 'COMPLETED'
        ),
    ADD CONSTRAINT chk_push_evaluation_exports_timestamps
        CHECK (
            updated_at >= created_at
            AND next_attempt_at >= created_at
            AND (completed_at IS NULL OR completed_at >= created_at)
            AND (expires_at IS NULL OR (completed_at IS NOT NULL AND expires_at >= completed_at))
        );

CREATE INDEX idx_push_evaluation_exports_claim
    ON push_evaluation_exports(status, next_attempt_at, lease_expires_at, id)
    WHERE status IN ('QUEUED', 'RUNNING');

CREATE OR REPLACE FUNCTION guard_terminal_push_evaluation_export()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        IF OLD.status IN ('COMPLETED', 'EXPIRED') THEN
            RAISE EXCEPTION 'terminal push evaluation export is immutable'
                USING ERRCODE = '23514';
        END IF;
        RETURN OLD;
    END IF;

    IF OLD.status = 'EXPIRED' THEN
        IF NEW IS DISTINCT FROM OLD THEN
            RAISE EXCEPTION 'expired push evaluation export is immutable'
                USING ERRCODE = '23514';
        END IF;
    ELSIF OLD.status = 'COMPLETED' THEN
        IF NEW.status = 'COMPLETED' AND NEW IS NOT DISTINCT FROM OLD THEN
            RETURN NEW;
        END IF;
        IF NEW.status <> 'EXPIRED'
            OR (
                to_jsonb(NEW) - ARRAY['status', 'updated_at']
            ) IS DISTINCT FROM (
                to_jsonb(OLD) - ARRAY['status', 'updated_at']
            )
            OR NEW.updated_at < OLD.updated_at
        THEN
            RAISE EXCEPTION 'completed push evaluation export is immutable'
                USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END
$$;

CREATE TRIGGER trg_push_evaluation_exports_terminal_immutable
    BEFORE UPDATE OR DELETE ON push_evaluation_exports
    FOR EACH ROW
    EXECUTE FUNCTION guard_terminal_push_evaluation_export();
