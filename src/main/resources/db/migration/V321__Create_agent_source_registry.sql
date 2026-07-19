-- Additive Source Registry foundation. Existing file_metadata and attachment APIs remain authoritative
-- until dual-write/backfill is enabled by a later migration and feature flag.

CREATE TABLE IF NOT EXISTS agent_sources
(
    source_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    owner_id VARCHAR(255) NOT NULL,
    tenant_id VARCHAR(120),
    project_id UUID,
    space_id UUID,
    access_scope VARCHAR(20) NOT NULL DEFAULT 'OWNER',
    display_name VARCHAR(1024) NOT NULL,
    normalized_name VARCHAR(1024) NOT NULL,
    aliases JSONB NOT NULL DEFAULT '[]'::jsonb,
    current_version_id UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at TIMESTAMPTZ,

    CONSTRAINT chk_agent_sources_owner_not_blank
        CHECK (btrim(owner_id) <> ''),
    CONSTRAINT chk_agent_sources_names_not_blank
        CHECK (btrim(display_name) <> '' AND btrim(normalized_name) <> ''),
    CONSTRAINT chk_agent_sources_aliases_array
        CHECK (jsonb_typeof(aliases) = 'array'),
    CONSTRAINT chk_agent_sources_access_scope
        CHECK (access_scope IN ('OWNER', 'TENANT', 'PROJECT', 'SPACE')),
    CONSTRAINT chk_agent_sources_scope_reference
        CHECK (
            access_scope = 'OWNER'
            OR (access_scope = 'TENANT' AND tenant_id IS NOT NULL AND btrim(tenant_id) <> '')
            OR (access_scope = 'PROJECT' AND project_id IS NOT NULL)
            OR (access_scope = 'SPACE' AND space_id IS NOT NULL)
        ),
    CONSTRAINT chk_agent_sources_deleted_at
        CHECK (deleted_at IS NULL OR deleted_at >= created_at)
);

CREATE TABLE IF NOT EXISTS agent_source_versions
(
    version_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    source_id UUID NOT NULL REFERENCES agent_sources(source_id) ON DELETE RESTRICT,
    version_number BIGINT NOT NULL,
    content_hash VARCHAR(64) NOT NULL,
    content_hash_algorithm VARCHAR(16) NOT NULL DEFAULT 'SHA-256',
    storage_uri TEXT NOT NULL,
    mime_type VARCHAR(255) NOT NULL,
    content_size_bytes BIGINT NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'UPLOADED',
    failure_code VARCHAR(64),
    failure_message TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    ready_at TIMESTAMPTZ,
    deleted_at TIMESTAMPTZ,

    CONSTRAINT uq_agent_source_versions_source_number UNIQUE (source_id, version_number),
    CONSTRAINT uq_agent_source_versions_source_version UNIQUE (source_id, version_id),
    CONSTRAINT chk_agent_source_versions_number CHECK (version_number > 0),
    CONSTRAINT chk_agent_source_versions_sha256 CHECK (
        content_hash_algorithm = 'SHA-256'
        AND content_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_source_versions_storage_uri CHECK (
        btrim(storage_uri) <> ''
        AND storage_uri ~ '^[A-Za-z][A-Za-z0-9+.-]*://[^[:space:]]+$'
    ),
    CONSTRAINT chk_agent_source_versions_mime_type CHECK (btrim(mime_type) <> ''),
    CONSTRAINT chk_agent_source_versions_size CHECK (content_size_bytes >= 0),
    CONSTRAINT chk_agent_source_versions_status CHECK (
        status IN ('UPLOADED', 'EXTRACTING', 'INDEXING', 'READY', 'FAILED', 'QUARANTINED', 'DELETED')
    ),
    CONSTRAINT chk_agent_source_versions_failure_code CHECK (
        failure_code IS NULL OR failure_code IN (
            'SOURCE_NOT_BOUND',
            'SOURCE_NOT_READY',
            'SOURCE_NOT_FOUND',
            'SOURCE_FORBIDDEN',
            'SOURCE_AMBIGUOUS',
            'SOURCE_GONE',
            'EXTRACTION_FAILED',
            'INDEXING_FAILED',
            'NO_RELEVANT_CHUNK',
            'STALE_SOURCE_VERSION',
            'PAYLOAD_TOO_LARGE'
        )
    ),
    CONSTRAINT chk_agent_source_versions_failure_state CHECK (
        (status IN ('FAILED', 'QUARANTINED') AND failure_code IS NOT NULL)
        OR (status NOT IN ('FAILED', 'QUARANTINED') AND failure_code IS NULL AND failure_message IS NULL)
    ),
    CONSTRAINT chk_agent_source_versions_failure_message CHECK (
        failure_message IS NULL OR failure_code IS NOT NULL
    ),
    CONSTRAINT chk_agent_source_versions_ready_at CHECK (
        status <> 'READY' OR ready_at IS NOT NULL
    ),
    CONSTRAINT chk_agent_source_versions_deleted_at CHECK (
        (status = 'DELETED' AND deleted_at IS NOT NULL)
        OR (status <> 'DELETED' AND deleted_at IS NULL)
    ),
    CONSTRAINT chk_agent_source_versions_timestamps CHECK (
        updated_at >= created_at
        AND (ready_at IS NULL OR ready_at >= created_at)
        AND (deleted_at IS NULL OR deleted_at >= created_at)
    )
);

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'fk_agent_sources_current_version'
    ) THEN
        ALTER TABLE agent_sources
            ADD CONSTRAINT fk_agent_sources_current_version
            FOREIGN KEY (source_id, current_version_id)
            REFERENCES agent_source_versions(source_id, version_id)
            DEFERRABLE INITIALLY DEFERRED;
    END IF;
END $$;

CREATE TABLE IF NOT EXISTS agent_session_artifact_bindings
(
    binding_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    session_id UUID NOT NULL REFERENCES chat_sessions(session_id) ON DELETE CASCADE,
    branch_id UUID NOT NULL,
    turn_id UUID NOT NULL,
    source_id UUID NOT NULL,
    version_id UUID NOT NULL,
    owner_id VARCHAR(255) NOT NULL,
    tenant_id VARCHAR(120),
    project_id UUID,
    space_id UUID,
    access_scope VARCHAR(20) NOT NULL,
    binding_type VARCHAR(20) NOT NULL,
    alias_at_bind_time VARCHAR(1024) NOT NULL,
    bound_by VARCHAR(20) NOT NULL,
    bound_by_actor_id VARCHAR(255),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_used_at TIMESTAMPTZ,
    deactivated_at TIMESTAMPTZ,

    CONSTRAINT fk_agent_session_artifact_binding_version
        FOREIGN KEY (source_id, version_id)
        REFERENCES agent_source_versions(source_id, version_id)
        ON DELETE RESTRICT,
    CONSTRAINT uq_agent_session_artifact_binding_dedup
        UNIQUE (session_id, branch_id, turn_id, source_id, version_id, binding_type),
    CONSTRAINT chk_agent_session_artifact_binding_type
        CHECK (binding_type IN ('EXPLICIT', 'INHERITED', 'RESOLVED')),
    CONSTRAINT chk_agent_session_artifact_binding_actor
        CHECK (bound_by IN ('USER', 'SYSTEM', 'TOOL')),
    CONSTRAINT chk_agent_session_artifact_binding_owner
        CHECK (btrim(owner_id) <> ''),
    CONSTRAINT chk_agent_session_artifact_binding_access_scope
        CHECK (access_scope IN ('OWNER', 'TENANT', 'PROJECT', 'SPACE')),
    CONSTRAINT chk_agent_session_artifact_binding_scope_reference
        CHECK (
            access_scope = 'OWNER'
            OR (access_scope = 'TENANT' AND tenant_id IS NOT NULL AND btrim(tenant_id) <> '')
            OR (access_scope = 'PROJECT' AND project_id IS NOT NULL)
            OR (access_scope = 'SPACE' AND space_id IS NOT NULL)
        ),
    CONSTRAINT chk_agent_session_artifact_binding_alias
        CHECK (btrim(alias_at_bind_time) <> ''),
    CONSTRAINT chk_agent_session_artifact_binding_timestamps
        CHECK (
            (last_used_at IS NULL OR last_used_at >= created_at)
            AND (deactivated_at IS NULL OR deactivated_at >= created_at)
        ),
    CONSTRAINT chk_agent_session_artifact_binding_active
        CHECK (
            (active AND deactivated_at IS NULL)
            OR (NOT active AND deactivated_at IS NOT NULL)
        )
);

CREATE INDEX IF NOT EXISTS idx_agent_sources_authorization_scope
    ON agent_sources(owner_id, tenant_id, project_id, space_id, updated_at DESC)
    WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_agent_sources_normalized_name
    ON agent_sources(owner_id, tenant_id, normalized_name)
    WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_agent_sources_aliases_gin
    ON agent_sources USING GIN (aliases);

CREATE INDEX IF NOT EXISTS idx_agent_source_versions_source_status
    ON agent_source_versions(source_id, status, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_source_versions_content_hash
    ON agent_source_versions(content_hash);

CREATE INDEX IF NOT EXISTS idx_agent_session_bindings_active_branch
    ON agent_session_artifact_bindings(session_id, branch_id, last_used_at DESC, created_at DESC)
    WHERE active;

CREATE INDEX IF NOT EXISTS idx_agent_session_bindings_turn
    ON agent_session_artifact_bindings(session_id, turn_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_session_bindings_source_version
    ON agent_session_artifact_bindings(source_id, version_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_session_bindings_scope_audit
    ON agent_session_artifact_bindings(owner_id, tenant_id, project_id, space_id, created_at DESC);

CREATE OR REPLACE FUNCTION enforce_agent_session_binding_scope_snapshot()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    current_owner_id VARCHAR(255);
    current_tenant_id VARCHAR(120);
    current_project_id UUID;
    current_space_id UUID;
    current_access_scope VARCHAR(20);
BEGIN
    SELECT
        source.owner_id,
        source.tenant_id,
        source.project_id,
        source.space_id,
        source.access_scope
    INTO
        current_owner_id,
        current_tenant_id,
        current_project_id,
        current_space_id,
        current_access_scope
    FROM agent_sources source
    WHERE source.source_id = NEW.source_id
    FOR SHARE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'agent source % does not exist', NEW.source_id
            USING ERRCODE = '23503';
    END IF;

    IF NEW.owner_id IS DISTINCT FROM current_owner_id
        OR NEW.tenant_id IS DISTINCT FROM current_tenant_id
        OR NEW.project_id IS DISTINCT FROM current_project_id
        OR NEW.space_id IS DISTINCT FROM current_space_id
        OR NEW.access_scope IS DISTINCT FROM current_access_scope THEN
        RAISE EXCEPTION 'binding ACL snapshot does not match current agent source scope'
            USING ERRCODE = '23514';
    END IF;

    RETURN NEW;
END $$;

DROP TRIGGER IF EXISTS trg_agent_session_binding_scope_snapshot
    ON agent_session_artifact_bindings;
CREATE TRIGGER trg_agent_session_binding_scope_snapshot
    BEFORE INSERT OR UPDATE OF source_id, owner_id, tenant_id, project_id, space_id, access_scope
    ON agent_session_artifact_bindings
    FOR EACH ROW
    EXECUTE FUNCTION enforce_agent_session_binding_scope_snapshot();

CREATE OR REPLACE FUNCTION reject_agent_source_version_identity_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.version_id IS DISTINCT FROM OLD.version_id
        OR NEW.source_id IS DISTINCT FROM OLD.source_id
        OR NEW.version_number IS DISTINCT FROM OLD.version_number
        OR NEW.content_hash IS DISTINCT FROM OLD.content_hash
        OR NEW.content_hash_algorithm IS DISTINCT FROM OLD.content_hash_algorithm
        OR NEW.mime_type IS DISTINCT FROM OLD.mime_type
        OR NEW.content_size_bytes IS DISTINCT FROM OLD.content_size_bytes
        OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'agent source version identity and content metadata are immutable'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END $$;

DROP TRIGGER IF EXISTS trg_agent_source_version_identity_immutable ON agent_source_versions;
CREATE TRIGGER trg_agent_source_version_identity_immutable
    BEFORE UPDATE ON agent_source_versions
    FOR EACH ROW
    EXECUTE FUNCTION reject_agent_source_version_identity_mutation();

CREATE OR REPLACE FUNCTION enforce_agent_source_version_status_transition()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.status = OLD.status THEN
        RETURN NEW;
    END IF;

    IF (OLD.status = 'UPLOADED' AND NEW.status IN ('EXTRACTING', 'FAILED', 'QUARANTINED', 'DELETED'))
        OR (OLD.status = 'EXTRACTING' AND NEW.status IN ('INDEXING', 'FAILED', 'QUARANTINED', 'DELETED'))
        OR (OLD.status = 'INDEXING' AND NEW.status IN ('READY', 'FAILED', 'QUARANTINED', 'DELETED'))
        OR (OLD.status = 'FAILED' AND NEW.status IN ('EXTRACTING', 'INDEXING', 'QUARANTINED', 'DELETED'))
        OR (OLD.status = 'QUARANTINED' AND NEW.status IN ('EXTRACTING', 'INDEXING', 'DELETED'))
        OR (OLD.status = 'READY' AND NEW.status IN ('QUARANTINED', 'DELETED')) THEN
        RETURN NEW;
    END IF;

    RAISE EXCEPTION 'invalid agent source version status transition: % -> %', OLD.status, NEW.status
        USING ERRCODE = '23514';
END $$;

DROP TRIGGER IF EXISTS trg_agent_source_version_status_transition ON agent_source_versions;
CREATE TRIGGER trg_agent_source_version_status_transition
    BEFORE UPDATE OF status ON agent_source_versions
    FOR EACH ROW
    EXECUTE FUNCTION enforce_agent_source_version_status_transition();

COMMENT ON TABLE agent_sources IS
    'Logical source identity and authorization scope; storage details are kept in internal version rows.';
COMMENT ON COLUMN agent_sources.current_version_id IS
    'Current immutable content version selected by the source registry; bindings remain pinned to their version.';
COMMENT ON TABLE agent_source_versions IS
    'Content-pinned source versions. SHA-256 is computed from actual raw bytes before persistence.';
COMMENT ON COLUMN agent_source_versions.storage_uri IS
    'Internal ArtifactStorage URI. It must never be exposed by public SourceHandle DTOs.';
COMMENT ON TABLE agent_session_artifact_bindings IS
    'Durable session/branch/turn bindings to an exact source version. ACL columns are an audit snapshot, never an authorization authority.';
COMMENT ON COLUMN agent_session_artifact_bindings.branch_id IS
    'Canonical branch identifier; intentionally independent from lexical follow-up inference.';
COMMENT ON COLUMN agent_session_artifact_bindings.access_scope IS
    'ACL snapshot captured at bind time. Runtime resolution must always re-authorize against the current agent_sources scope.';
