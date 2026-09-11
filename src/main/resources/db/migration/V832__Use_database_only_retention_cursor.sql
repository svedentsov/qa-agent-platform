-- Cutover replaces the filesystem scan, not a second compatible cursor mode.
SET LOCAL lock_timeout = '2s';

DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM push_retention_orphan_scan
        WHERE lease_expires_at > clock_timestamp()
    ) THEN
        RAISE EXCEPTION 'DATABASE_STORAGE_CUTOVER_REQUIRES_IDLE_RETENTION' USING ERRCODE='23514';
    END IF;
END;
$$;

ALTER TABLE push_retention_orphan_scan
    DROP CONSTRAINT chk_push_retention_orphan_scan_key,
    DROP CONSTRAINT chk_push_retention_orphan_scan_cursor;

UPDATE push_retention_orphan_scan
SET scan_key=CASE scan_key
        WHEN 'push-filesystem-orphans-v1' THEN 'push-database-orphans-v1'
        WHEN 'push-semantic-filesystem-orphans-v1' THEN 'push-semantic-database-orphans-v1'
    END, cursor_key=NULL,
    lease_owner=NULL, lease_token=NULL, lease_expires_at=NULL,
    updated_at=clock_timestamp();

ALTER TABLE push_retention_orphan_scan
    ADD CONSTRAINT chk_push_retention_orphan_scan_key
        CHECK (scan_key IN ('push-database-orphans-v1','push-semantic-database-orphans-v1')),
    ADD CONSTRAINT chk_push_retention_orphan_scan_cursor
        CHECK (
            cursor_key IS NULL OR (scan_key='push-database-orphans-v1' AND cursor_key ~
            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/(0|2/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})$'
            ) OR (scan_key='push-semantic-database-orphans-v1' AND cursor_key ~
            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/[34]/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
            )
        );

COMMENT ON TABLE push_retention_orphan_scan IS
    'Fenced durable continuation for bounded PostgreSQL-only Push Quality orphan scans.';
COMMENT ON COLUMN push_retention_orphan_scan.cursor_key IS
    'Exclusive PostgreSQL metadata continuation; source or staged lease identity, never a path.';
