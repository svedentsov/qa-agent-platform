-- Durable, singleton continuation and fencing for filesystem orphan scans.
-- A database-owned lease prevents concurrent workers from validating the same
-- page, while cursor_key lets deterministic traversal survive restarts.

CREATE TABLE push_retention_orphan_scan
(
    scan_key VARCHAR(80) PRIMARY KEY,
    cursor_key VARCHAR(112),
    lease_owner VARCHAR(160),
    lease_token UUID,
    lease_expires_at TIMESTAMPTZ,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT statement_timestamp(),

    CONSTRAINT chk_push_retention_orphan_scan_key
        CHECK (scan_key = 'push-filesystem-orphans-v1'),
    CONSTRAINT chk_push_retention_orphan_scan_cursor
        CHECK (
            cursor_key IS NULL
            OR cursor_key ~ (
                '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-'
                '[0-9a-f]{4}-[0-9a-f]{12}/'
                '[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-'
                '[0-9a-f]{4}-[0-9a-f]{12}/[01]$'
            )
            OR cursor_key ~ (
                '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-'
                '[0-9a-f]{4}-[0-9a-f]{12}/'
                '[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-'
                '[0-9a-f]{4}-[0-9a-f]{12}/2/'
                '[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-'
                '[0-9a-f]{4}-[0-9a-f]{12}$'
            )
        ),
    CONSTRAINT chk_push_retention_orphan_scan_lease
        CHECK (
            (
                lease_owner IS NULL
                AND lease_token IS NULL
                AND lease_expires_at IS NULL
            )
            OR
            (
                lease_owner IS NOT NULL
                AND lease_token IS NOT NULL
                AND lease_expires_at IS NOT NULL
            )
        )
);

INSERT INTO push_retention_orphan_scan(scan_key)
VALUES ('push-filesystem-orphans-v1');

REVOKE ALL ON TABLE push_retention_orphan_scan FROM PUBLIC;

DO $pushquality_orphan_scan_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, UPDATE ON TABLE push_retention_orphan_scan TO qa_runtime;
    END IF;
END
$pushquality_orphan_scan_acl$;

COMMENT ON TABLE push_retention_orphan_scan IS
    'Fenced durable continuation for bounded Push Quality orphan scans.';
COMMENT ON COLUMN push_retention_orphan_scan.cursor_key IS
    'Opaque exclusive filesystem traversal continuation; never a path.';
