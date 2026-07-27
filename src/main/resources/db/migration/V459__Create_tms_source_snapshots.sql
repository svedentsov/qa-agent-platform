-- Canonical, immutable TMS snapshots used by the agent-runtime evidence ledger.
-- The source/version rows remain in the existing Source Registry; this table owns the bytes
-- referenced by the internal tms-snapshot:// storage URI so evidence stays reproducible even
-- after the mutable test_cases row changes or is deleted.

CREATE TABLE IF NOT EXISTS agent_tms_source_snapshots
(
    source_id UUID NOT NULL,
    version_id UUID NOT NULL,
    test_case_id UUID NOT NULL,
    canonical_payload TEXT NOT NULL,
    content_hash VARCHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT pk_agent_tms_source_snapshots
        PRIMARY KEY (source_id, version_id),
    CONSTRAINT fk_agent_tms_source_snapshot_version
        FOREIGN KEY (source_id, version_id)
        REFERENCES agent_source_versions(source_id, version_id)
        ON DELETE RESTRICT,
    CONSTRAINT uq_agent_tms_source_snapshot_fact
        UNIQUE (test_case_id, content_hash),
    CONSTRAINT chk_agent_tms_source_snapshot_payload
        CHECK (btrim(canonical_payload) <> ''),
    CONSTRAINT chk_agent_tms_source_snapshot_hash
        CHECK (
            content_hash ~ '^[0-9a-f]{64}$'
            AND content_hash = encode(
                digest(convert_to(canonical_payload, 'UTF8'), 'sha256'),
                'hex'
            )
        )
);

CREATE INDEX IF NOT EXISTS idx_agent_tms_source_snapshots_test_case
    ON agent_tms_source_snapshots(test_case_id, created_at DESC);

CREATE OR REPLACE FUNCTION reject_agent_tms_source_snapshot_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'agent TMS source snapshots are append-only'
        USING ERRCODE = '23514';
END $$;

DROP TRIGGER IF EXISTS trg_agent_tms_source_snapshot_append_only
    ON agent_tms_source_snapshots;
CREATE TRIGGER trg_agent_tms_source_snapshot_append_only
    BEFORE UPDATE OR DELETE ON agent_tms_source_snapshots
    FOR EACH ROW
    EXECUTE FUNCTION reject_agent_tms_source_snapshot_mutation();

REVOKE ALL ON TABLE agent_tms_source_snapshots FROM PUBLIC;

DO $agent_tms_snapshot_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT ON TABLE agent_tms_source_snapshots TO qa_runtime;
    END IF;
END;
$agent_tms_snapshot_acl$;

COMMENT ON TABLE agent_tms_source_snapshots IS
    'Append-only canonical TMS test-case bytes pinned to Source Registry versions used by agent evidence.';
COMMENT ON COLUMN agent_tms_source_snapshots.test_case_id IS
    'Stable origin identifier retained without a live FK so historical evidence survives TMS deletion.';
COMMENT ON COLUMN agent_tms_source_snapshots.canonical_payload IS
    'Canonical UTF-8 JSON bytes whose SHA-256 is stored in the immutable Source Registry version.';
