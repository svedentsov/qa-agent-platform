CREATE TABLE IF NOT EXISTS agent_runtime_artifacts (
    artifact_id       VARCHAR(160) PRIMARY KEY,
    kind              VARCHAR(200) NOT NULL,
    content_hash      VARCHAR(64) NOT NULL,
    original_length   INTEGER NOT NULL,
    preview           TEXT NOT NULL,
    created_at        TIMESTAMPTZ NOT NULL,
    metadata          JSONB NOT NULL,
    media_type        VARCHAR(255) NOT NULL,
    schema_version    VARCHAR(100) NOT NULL,
    expires_at        TIMESTAMPTZ NOT NULL,
    content           TEXT NOT NULL,
    CONSTRAINT chk_agent_runtime_artifact_id
        CHECK (artifact_id LIKE 'runtime-artifact-v2-%'),
    CONSTRAINT chk_agent_runtime_artifact_hash
        CHECK (content_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_agent_runtime_artifact_length
        CHECK (original_length >= 0),
    CONSTRAINT chk_agent_runtime_artifact_metadata
        CHECK (jsonb_typeof(metadata) = 'object'),
    CONSTRAINT chk_agent_runtime_artifact_expiry
        CHECK (expires_at >= created_at)
);

CREATE INDEX IF NOT EXISTS idx_agent_runtime_artifacts_expiry
    ON agent_runtime_artifacts (expires_at, artifact_id);

CREATE TABLE IF NOT EXISTS agent_runtime_artifact_audits (
    audit_id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    artifact_id           VARCHAR(160) NOT NULL,
    action                VARCHAR(64) NOT NULL,
    status                VARCHAR(64),
    excluded_from_evidence BOOLEAN,
    reason_code           VARCHAR(128),
    remediation           TEXT,
    snapshot_hash         VARCHAR(64),
    actor                 VARCHAR(255),
    created_at            TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT chk_agent_runtime_artifact_audit_hash
        CHECK (snapshot_hash IS NULL OR snapshot_hash ~ '^[0-9a-f]{64}$')
);

CREATE INDEX IF NOT EXISTS idx_agent_runtime_artifact_audits_artifact
    ON agent_runtime_artifact_audits (artifact_id, created_at DESC);

-- Flyway and the application use different roles.  The runtime role needs only
-- the operations exercised by AgentRuntimeArtifactStore: read/insert/delete
-- artifact rows, append metadata-only audit rows, and consume the audit identity
-- sequence.  It must not update or delete audit history and does not need to
-- read the audit table or mutate the sequence directly.
DO $agent_runtime_artifact_privileges$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT USAGE ON SCHEMA public TO qa_runtime;

        REVOKE ALL ON TABLE agent_runtime_artifacts FROM qa_runtime;
        GRANT SELECT, INSERT, DELETE ON TABLE agent_runtime_artifacts TO qa_runtime;

        REVOKE ALL ON TABLE agent_runtime_artifact_audits FROM qa_runtime;
        GRANT INSERT ON TABLE agent_runtime_artifact_audits TO qa_runtime;

        REVOKE ALL ON SEQUENCE agent_runtime_artifact_audits_audit_id_seq FROM qa_runtime;
        GRANT USAGE ON SEQUENCE agent_runtime_artifact_audits_audit_id_seq TO qa_runtime;
    END IF;
END;
$agent_runtime_artifact_privileges$;

COMMENT ON TABLE agent_runtime_artifacts IS
    'Database-only durable runtime artifacts; content is plaintext PostgreSQL data and never a filesystem fallback.';

COMMENT ON TABLE agent_runtime_artifact_audits IS
    'Metadata-only integrity and retention audit records; raw artifact content is never copied here.';
