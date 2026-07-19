-- Persisted branch identity and database-enforced binding coordinates.
-- V321 intentionally accepted an opaque branch UUID while the runtime was transitional.  From
-- this migration onward a binding can only point at a server-registered branch and an accepted
-- USER message in the same session.

CREATE OR REPLACE FUNCTION agent_default_branch_id(p_session_id UUID)
RETURNS UUID
LANGUAGE plpgsql
IMMUTABLE
STRICT
PARALLEL SAFE
AS $$
DECLARE
    namespace_id CONSTANT UUID := '52a7d4c6-1e2b-4f31-9b58-a40f6d8372c5';
    digest_bytes BYTEA;
    digest_hex TEXT;
BEGIN
    -- Equivalent to UUID.nameUUIDFromBytes(namespace-bytes || session-bytes): MD5 with RFC 4122
    -- version/variant bits. Keeping this in the database prevents a caller-selected UUID from
    -- masquerading as the canonical default branch.
    digest_bytes := digest(uuid_send(namespace_id) || uuid_send(p_session_id), 'md5');
    digest_bytes := set_byte(digest_bytes, 6, (get_byte(digest_bytes, 6) & 15) | 48);
    digest_bytes := set_byte(digest_bytes, 8, (get_byte(digest_bytes, 8) & 63) | 128);
    digest_hex := encode(digest_bytes, 'hex');
    RETURN (
        substr(digest_hex, 1, 8) || '-' ||
        substr(digest_hex, 9, 4) || '-' ||
        substr(digest_hex, 13, 4) || '-' ||
        substr(digest_hex, 17, 4) || '-' ||
        substr(digest_hex, 21, 12)
    )::UUID;
END $$;

CREATE UNIQUE INDEX IF NOT EXISTS uq_chat_messages_session_id_id
    ON chat_messages(session_id, id);

CREATE TABLE IF NOT EXISTS agent_chat_branches
(
    branch_id UUID PRIMARY KEY,
    session_id UUID NOT NULL REFERENCES chat_sessions(session_id) ON DELETE CASCADE,
    branch_kind VARCHAR(16) NOT NULL DEFAULT 'DEFAULT',
    parent_branch_id UUID,
    fork_point_turn_id UUID,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    optimistic_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT uq_agent_chat_branches_session_branch UNIQUE (session_id, branch_id),
    CONSTRAINT chk_agent_chat_branches_kind CHECK (branch_kind IN ('DEFAULT', 'FORK')),
    CONSTRAINT chk_agent_chat_branches_actor CHECK (btrim(created_by) <> ''),
    CONSTRAINT chk_agent_chat_branches_version CHECK (optimistic_version >= 0),
    CONSTRAINT chk_agent_chat_branches_timestamps CHECK (updated_at >= created_at),
    CONSTRAINT chk_agent_chat_branches_shape CHECK (
        (
            branch_kind = 'DEFAULT'
            AND branch_id = agent_default_branch_id(session_id)
            AND parent_branch_id IS NULL
            AND fork_point_turn_id IS NULL
        )
        OR (
            branch_kind = 'FORK'
            AND parent_branch_id IS NOT NULL
            AND fork_point_turn_id IS NOT NULL
            AND branch_id <> session_id
            AND branch_id <> parent_branch_id
        )
    ),
    CONSTRAINT fk_agent_chat_branches_parent
        FOREIGN KEY (session_id, parent_branch_id)
        REFERENCES agent_chat_branches(session_id, branch_id)
        DEFERRABLE INITIALLY DEFERRED,
    CONSTRAINT fk_agent_chat_branches_fork_turn
        FOREIGN KEY (session_id, fork_point_turn_id)
        REFERENCES chat_messages(session_id, id)
        DEFERRABLE INITIALLY DEFERRED
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_agent_chat_branches_default_session
    ON agent_chat_branches(session_id)
    WHERE branch_kind = 'DEFAULT';

CREATE INDEX IF NOT EXISTS idx_agent_chat_branches_session_active
    ON agent_chat_branches(session_id, active, updated_at DESC);

CREATE OR REPLACE FUNCTION enforce_agent_chat_branch_lineage_and_cas()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    fork_role VARCHAR(50);
    parent_active BOOLEAN;
BEGIN
    IF NEW.branch_kind = 'FORK' THEN
        SELECT message.role
          INTO fork_role
          FROM chat_messages message
         WHERE message.session_id = NEW.session_id
           AND message.id = NEW.fork_point_turn_id
         FOR KEY SHARE;
        IF NOT FOUND OR fork_role <> 'USER' THEN
            RAISE EXCEPTION 'fork point must be an accepted USER message in the same session'
                USING ERRCODE = '23514';
        END IF;

        SELECT branch.active
          INTO parent_active
          FROM agent_chat_branches branch
         WHERE branch.session_id = NEW.session_id
           AND branch.branch_id = NEW.parent_branch_id
         FOR KEY SHARE;
        IF NOT FOUND OR NOT parent_active THEN
            RAISE EXCEPTION 'fork parent must be an active registered branch in the same session'
                USING ERRCODE = '23514';
        END IF;
    END IF;

    IF TG_OP = 'UPDATE' THEN
        IF NEW.active IS DISTINCT FROM OLD.active
            OR NEW.updated_at IS DISTINCT FROM OLD.updated_at
            OR NEW.optimistic_version IS DISTINCT FROM OLD.optimistic_version THEN
            IF NEW.optimistic_version <> OLD.optimistic_version + 1
                OR NEW.updated_at <= OLD.updated_at THEN
                RAISE EXCEPTION 'agent chat branch state update requires optimistic_version CAS and a newer updated_at'
                    USING ERRCODE = '23514';
            END IF;
        END IF;
    END IF;
    RETURN NEW;
END $$;

DROP TRIGGER IF EXISTS trg_agent_chat_branch_lineage_and_cas
    ON agent_chat_branches;
CREATE TRIGGER trg_agent_chat_branch_lineage_and_cas
    BEFORE INSERT OR UPDATE ON agent_chat_branches
    FOR EACH ROW
    EXECUTE FUNCTION enforce_agent_chat_branch_lineage_and_cas();

-- Normalize V321 transitional rows before attaching the branch FK. A session had no durable fork
-- semantics at that point, so all such rows belong to its single canonical default branch. Rows
-- which cannot be proven to belong to an accepted USER turn are retained as an audit snapshot
-- before removal; migration repair must never erase unverifiable lineage without a trace.
CREATE TABLE IF NOT EXISTS agent_session_artifact_binding_migration_quarantine
(
    binding_id UUID PRIMARY KEY,
    reason_code VARCHAR(64) NOT NULL,
    binding_snapshot JSONB NOT NULL,
    quarantined_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT chk_agent_session_binding_quarantine_reason
        CHECK (reason_code IN ('TURN_NOT_ACCEPTED_USER', 'DUPLICATE_TRANSITIONAL_BRANCH'))
);

INSERT INTO agent_session_artifact_binding_migration_quarantine(
    binding_id, reason_code, binding_snapshot
)
SELECT
    binding.binding_id,
    'TURN_NOT_ACCEPTED_USER',
    to_jsonb(binding)
FROM agent_session_artifact_bindings binding
WHERE NOT EXISTS (
    SELECT 1
    FROM chat_messages message
    WHERE message.session_id = binding.session_id
      AND message.id = binding.turn_id
      AND message.role = 'USER'
)
ON CONFLICT (binding_id) DO NOTHING;

DELETE FROM agent_session_artifact_bindings binding
WHERE NOT EXISTS (
    SELECT 1
    FROM chat_messages message
    WHERE message.session_id = binding.session_id
      AND message.id = binding.turn_id
      AND message.role = 'USER'
);

WITH duplicate_bindings AS (
    SELECT duplicate.binding_id, to_jsonb(duplicate) AS binding_snapshot
    FROM agent_session_artifact_bindings duplicate
    JOIN agent_session_artifact_bindings retained
      ON duplicate.session_id = retained.session_id
     AND duplicate.turn_id = retained.turn_id
     AND duplicate.source_id = retained.source_id
     AND duplicate.version_id = retained.version_id
     AND duplicate.binding_type = retained.binding_type
     AND duplicate.branch_id <> retained.branch_id
     AND duplicate.binding_id > retained.binding_id
)
INSERT INTO agent_session_artifact_binding_migration_quarantine(
    binding_id, reason_code, binding_snapshot
)
SELECT binding_id, 'DUPLICATE_TRANSITIONAL_BRANCH', binding_snapshot
FROM duplicate_bindings
ON CONFLICT (binding_id) DO NOTHING;

DELETE FROM agent_session_artifact_bindings duplicate
USING agent_session_artifact_binding_migration_quarantine quarantine
WHERE duplicate.binding_id = quarantine.binding_id
  AND quarantine.reason_code = 'DUPLICATE_TRANSITIONAL_BRANCH';

INSERT INTO agent_chat_branches(
    branch_id, session_id, branch_kind, active, created_by, created_at, updated_at
)
SELECT DISTINCT
    agent_default_branch_id(binding.session_id),
    binding.session_id,
    'DEFAULT',
    TRUE,
    'V328_MIGRATION',
    now(),
    now()
FROM agent_session_artifact_bindings binding
ON CONFLICT (branch_id) DO NOTHING;

UPDATE agent_session_artifact_bindings binding
SET branch_id = agent_default_branch_id(binding.session_id)
WHERE binding.branch_id <> agent_default_branch_id(binding.session_id);

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'fk_agent_session_binding_registered_branch'
    ) THEN
        ALTER TABLE agent_session_artifact_bindings
            ADD CONSTRAINT fk_agent_session_binding_registered_branch
            FOREIGN KEY (session_id, branch_id)
            REFERENCES agent_chat_branches(session_id, branch_id)
            ON DELETE RESTRICT
            DEFERRABLE INITIALLY DEFERRED;
    END IF;
END $$;

CREATE OR REPLACE FUNCTION enforce_agent_session_binding_coordinates()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    registered_active BOOLEAN;
    accepted_role VARCHAR(50);
BEGIN
    SELECT branch.active
      INTO registered_active
      FROM agent_chat_branches branch
     WHERE branch.session_id = NEW.session_id
       AND branch.branch_id = NEW.branch_id
     FOR KEY SHARE;

    IF NOT FOUND OR NOT registered_active THEN
        RAISE EXCEPTION 'binding branch is not an active registered branch of the session'
            USING ERRCODE = '23514';
    END IF;

    SELECT message.role
      INTO accepted_role
      FROM chat_messages message
     WHERE message.session_id = NEW.session_id
       AND message.id = NEW.turn_id
     FOR KEY SHARE;

    IF NOT FOUND OR accepted_role <> 'USER' THEN
        RAISE EXCEPTION 'binding turn must be an accepted USER message in the same session'
            USING ERRCODE = '23514';
    END IF;

    RETURN NEW;
END $$;

DROP TRIGGER IF EXISTS trg_agent_session_binding_coordinates
    ON agent_session_artifact_bindings;
CREATE TRIGGER trg_agent_session_binding_coordinates
    BEFORE INSERT OR UPDATE OF session_id, branch_id, turn_id
    ON agent_session_artifact_bindings
    FOR EACH ROW
    EXECUTE FUNCTION enforce_agent_session_binding_coordinates();

CREATE OR REPLACE FUNCTION reject_agent_session_binding_identity_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.binding_id IS DISTINCT FROM OLD.binding_id
        OR NEW.session_id IS DISTINCT FROM OLD.session_id
        OR NEW.branch_id IS DISTINCT FROM OLD.branch_id
        OR NEW.turn_id IS DISTINCT FROM OLD.turn_id
        OR NEW.source_id IS DISTINCT FROM OLD.source_id
        OR NEW.version_id IS DISTINCT FROM OLD.version_id
        OR NEW.owner_id IS DISTINCT FROM OLD.owner_id
        OR NEW.tenant_id IS DISTINCT FROM OLD.tenant_id
        OR NEW.project_id IS DISTINCT FROM OLD.project_id
        OR NEW.space_id IS DISTINCT FROM OLD.space_id
        OR NEW.access_scope IS DISTINCT FROM OLD.access_scope
        OR NEW.binding_type IS DISTINCT FROM OLD.binding_type
        OR NEW.alias_at_bind_time IS DISTINCT FROM OLD.alias_at_bind_time
        OR NEW.bound_by IS DISTINCT FROM OLD.bound_by
        OR NEW.bound_by_actor_id IS DISTINCT FROM OLD.bound_by_actor_id
        OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'agent session binding identity, coordinates, ACL snapshot and provenance are immutable'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END $$;

DROP TRIGGER IF EXISTS trg_agent_session_binding_identity_immutable
    ON agent_session_artifact_bindings;
CREATE TRIGGER trg_agent_session_binding_identity_immutable
    BEFORE UPDATE ON agent_session_artifact_bindings
    FOR EACH ROW
    EXECUTE FUNCTION reject_agent_session_binding_identity_mutation();

CREATE TABLE IF NOT EXISTS agent_session_artifact_binding_origins
(
    binding_id UUID NOT NULL
        REFERENCES agent_session_artifact_bindings(binding_id) ON DELETE RESTRICT,
    origin_type VARCHAR(32) NOT NULL,
    origin_id UUID NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT pk_agent_session_artifact_binding_origins
        PRIMARY KEY (binding_id, origin_type, origin_id),
    CONSTRAINT fk_agent_session_binding_origin
        FOREIGN KEY (origin_type, origin_id)
        REFERENCES agent_source_legacy_origins(origin_type, origin_id)
        ON DELETE RESTRICT,
    CONSTRAINT chk_agent_session_binding_origin_type
        CHECK (origin_type IN ('FILE_METADATA', 'KNOWLEDGE_PAGE'))
);

CREATE INDEX IF NOT EXISTS idx_agent_session_binding_origins_origin
    ON agent_session_artifact_binding_origins(origin_type, origin_id, created_at DESC);

CREATE OR REPLACE FUNCTION enforce_agent_session_binding_origin_lineage()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    binding_source_id UUID;
    binding_version_id UUID;
    origin_source_id UUID;
    canonical_origin_type VARCHAR(32);
    canonical_origin_id UUID;
    provenance_exists BOOLEAN;
BEGIN
    SELECT binding.source_id, binding.version_id
      INTO binding_source_id, binding_version_id
      FROM agent_session_artifact_bindings binding
     WHERE binding.binding_id = NEW.binding_id
     FOR KEY SHARE;

    SELECT origin.source_id, origin.canonical_origin_type, origin.canonical_origin_id
      INTO origin_source_id, canonical_origin_type, canonical_origin_id
      FROM agent_source_legacy_origins origin
     WHERE origin.origin_type = NEW.origin_type
       AND origin.origin_id = NEW.origin_id
     FOR SHARE;

    SELECT EXISTS (
        SELECT 1
          FROM agent_source_legacy_version_lineage lineage
         WHERE lineage.origin_type = canonical_origin_type
           AND lineage.origin_id = canonical_origin_id
           AND lineage.source_id = binding_source_id
           AND lineage.version_id = binding_version_id
    ) OR EXISTS (
        SELECT 1
          FROM agent_source_file_upload_receipts receipt
         WHERE receipt.source_id = binding_source_id
           AND receipt.version_id = binding_version_id
           AND (
                (NEW.origin_type = 'FILE_METADATA' AND receipt.file_id = NEW.origin_id)
                OR (NEW.origin_type = 'KNOWLEDGE_PAGE' AND receipt.knowledge_page_id = NEW.origin_id)
           )
    ) INTO provenance_exists;

    IF binding_source_id IS DISTINCT FROM origin_source_id OR NOT provenance_exists THEN
        RAISE EXCEPTION 'binding origin does not match the pinned source version'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END $$;

DROP TRIGGER IF EXISTS trg_agent_session_binding_origin_lineage
    ON agent_session_artifact_binding_origins;
CREATE TRIGGER trg_agent_session_binding_origin_lineage
    BEFORE INSERT OR UPDATE ON agent_session_artifact_binding_origins
    FOR EACH ROW
    EXECUTE FUNCTION enforce_agent_session_binding_origin_lineage();

CREATE OR REPLACE FUNCTION reject_agent_session_binding_origin_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'agent session binding origins are append-only'
        USING ERRCODE = '23514';
END $$;

DROP TRIGGER IF EXISTS trg_agent_session_binding_origin_append_only
    ON agent_session_artifact_binding_origins;
CREATE TRIGGER trg_agent_session_binding_origin_append_only
    BEFORE UPDATE OR DELETE ON agent_session_artifact_binding_origins
    FOR EACH ROW
    EXECUTE FUNCTION reject_agent_session_binding_origin_mutation();

CREATE OR REPLACE FUNCTION reject_agent_chat_branch_identity_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.branch_id IS DISTINCT FROM OLD.branch_id
        OR NEW.session_id IS DISTINCT FROM OLD.session_id
        OR NEW.branch_kind IS DISTINCT FROM OLD.branch_kind
        OR NEW.parent_branch_id IS DISTINCT FROM OLD.parent_branch_id
        OR NEW.fork_point_turn_id IS DISTINCT FROM OLD.fork_point_turn_id
        OR NEW.created_by IS DISTINCT FROM OLD.created_by
        OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'agent chat branch identity and lineage are immutable'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END $$;

DROP TRIGGER IF EXISTS trg_agent_chat_branch_identity_immutable
    ON agent_chat_branches;
CREATE TRIGGER trg_agent_chat_branch_identity_immutable
    BEFORE UPDATE ON agent_chat_branches
    FOR EACH ROW
    EXECUTE FUNCTION reject_agent_chat_branch_identity_mutation();

COMMENT ON TABLE agent_chat_branches IS
    'Server-owned durable branch registry. Bindings reference this table and never trust a client-supplied branch UUID.';
COMMENT ON FUNCTION agent_default_branch_id(UUID) IS
    'Canonical deterministic default branch identity, byte-for-byte equivalent to AgentRuntimeCorrelationIds.defaultBranchIdForSession.';
COMMENT ON COLUMN agent_chat_branches.fork_point_turn_id IS
    'Accepted message at which a future persisted fork was created; NULL only for the canonical default branch.';
COMMENT ON TABLE agent_session_artifact_binding_origins IS
    'Immutable compatibility lineage from a durable source binding back to the exact explicit legacy file/page selections.';
COMMENT ON TABLE agent_session_artifact_binding_migration_quarantine IS
    'Audit snapshots of unverifiable or duplicate transitional V321 bindings removed while durable branch constraints are installed.';
