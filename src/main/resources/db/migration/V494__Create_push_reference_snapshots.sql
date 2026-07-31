CREATE TABLE push_reference_snapshots
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id)
        ON DELETE RESTRICT,
    version INTEGER NOT NULL,
    name VARCHAR(160) NOT NULL,
    schema_version VARCHAR(80) NOT NULL,
    effective_from TIMESTAMPTZ NOT NULL,
    effective_to TIMESTAMPTZ NOT NULL,
    payload_json JSONB NOT NULL,
    payload_hash CHAR(64) NOT NULL,
    created_by VARCHAR(160) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),

    CONSTRAINT uq_push_reference_snapshot_version
        UNIQUE (project_id, version),
    CONSTRAINT uq_push_reference_snapshot_payload
        UNIQUE (project_id, payload_hash),
    CONSTRAINT chk_push_reference_snapshot_version
        CHECK (version > 0),
    CONSTRAINT chk_push_reference_snapshot_schema
        CHECK (schema_version = 'push-reference-snapshot-v1'),
    CONSTRAINT chk_push_reference_snapshot_window
        CHECK (effective_from < effective_to),
    CONSTRAINT chk_push_reference_snapshot_payload
        CHECK (
            jsonb_typeof(payload_json) = 'object'
            AND payload_json ->> 'schemaVersion'
                = 'push-reference-snapshot-v1'
        ),
    CONSTRAINT chk_push_reference_snapshot_hash
        CHECK (payload_hash ~ '^[0-9a-f]{64}$')
);

CREATE INDEX idx_push_reference_snapshot_effective
    ON push_reference_snapshots(
        project_id,
        effective_from,
        effective_to,
        version DESC
    );

CREATE TRIGGER trg_push_reference_snapshots_immutable
    BEFORE UPDATE OR DELETE ON push_reference_snapshots
    FOR EACH ROW
    EXECUTE FUNCTION reject_pushquality_append_only_mutation();

REVOKE ALL ON TABLE push_reference_snapshots FROM PUBLIC;

DO $push_reference_snapshot_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT
            ON TABLE push_reference_snapshots TO qa_runtime;
    END IF;
END
$push_reference_snapshot_acl$;

COMMENT ON TABLE push_reference_snapshots IS
    'Immutable project-scoped brand, catalog, offer, eligibility and SLA source-of-truth snapshots; never contains recipient or push content.';

COMMENT ON COLUMN push_reference_snapshots.payload_hash IS
    'Canonical SHA-256 used for idempotent publication and run pinning.';
