ALTER TABLE agent_async_delegations
    ADD COLUMN IF NOT EXISTS context_packet_json JSONB,
    ADD COLUMN IF NOT EXISTS context_packet_digest VARCHAR(64),
    ADD COLUMN IF NOT EXISTS context_packet_key_id VARCHAR(160),
    ADD COLUMN IF NOT EXISTS context_packet_expires_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS context_packet_schema_version VARCHAR(32);

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'chk_agent_async_delegations_context_packet_complete'
    ) THEN
        ALTER TABLE agent_async_delegations
            ADD CONSTRAINT chk_agent_async_delegations_context_packet_complete
            CHECK (
                (context_packet_json IS NULL
                    AND context_packet_digest IS NULL
                    AND context_packet_key_id IS NULL
                    AND context_packet_expires_at IS NULL
                    AND context_packet_schema_version IS NULL)
                OR
                (context_packet_json IS NOT NULL
                    AND context_packet_digest ~ '^[0-9a-f]{64}$'
                    AND NULLIF(BTRIM(context_packet_key_id), '') IS NOT NULL
                    AND context_packet_expires_at IS NOT NULL
                    AND NULLIF(BTRIM(context_packet_schema_version), '') IS NOT NULL)
            ) NOT VALID;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'chk_agent_async_delegations_context_packet_identity'
    ) THEN
        ALTER TABLE agent_async_delegations
            ADD CONSTRAINT chk_agent_async_delegations_context_packet_identity
            CHECK (
                context_packet_json IS NULL
                OR (
                    jsonb_typeof(context_packet_json) = 'object'
                    AND context_packet_json ->> 'keyId' = context_packet_key_id
                    AND context_packet_json ->> 'schemaVersion' = context_packet_schema_version
                    AND (context_packet_json ->> 'expiresAt')::timestamptz = context_packet_expires_at
                    AND context_packet_json ->> 'integritySignature' IS NOT NULL
                    AND context_packet_json ->> 'allowScopeExpansion' = 'false'
                )
            ) NOT VALID;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'chk_agent_async_delegations_context_packet_no_internal_fields'
    ) THEN
        ALTER TABLE agent_async_delegations
            ADD CONSTRAINT chk_agent_async_delegations_context_packet_no_internal_fields
            CHECK (
                context_packet_json IS NULL
                OR context_packet_json::text !~* '"(secret|storageUri|filePath|ownerId)"[[:space:]]*:'
            ) NOT VALID;
    END IF;
END $$;

CREATE OR REPLACE FUNCTION guard_agent_async_delegation_identity()
RETURNS TRIGGER AS $$
BEGIN
    IF NEW.handle_id IS DISTINCT FROM OLD.handle_id
       OR NEW.parent_execution_id IS DISTINCT FROM OLD.parent_execution_id
       OR NEW.child_execution_id IS DISTINCT FROM OLD.child_execution_id
       OR NEW.session_id IS DISTINCT FROM OLD.session_id
       OR NEW.target IS DISTINCT FROM OLD.target
       OR NEW.created_at IS DISTINCT FROM OLD.created_at
       OR NEW.context_packet_json IS DISTINCT FROM OLD.context_packet_json
       OR NEW.context_packet_digest IS DISTINCT FROM OLD.context_packet_digest
       OR NEW.context_packet_key_id IS DISTINCT FROM OLD.context_packet_key_id
       OR NEW.context_packet_expires_at IS DISTINCT FROM OLD.context_packet_expires_at
       OR NEW.context_packet_schema_version IS DISTINCT FROM OLD.context_packet_schema_version THEN
        RAISE EXCEPTION 'agent_async_delegations identity/context packet is immutable for handle %', OLD.handle_id
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_guard_agent_async_delegation_identity ON agent_async_delegations;
CREATE TRIGGER trg_guard_agent_async_delegation_identity
    BEFORE UPDATE ON agent_async_delegations
    FOR EACH ROW
    EXECUTE FUNCTION guard_agent_async_delegation_identity();

CREATE INDEX IF NOT EXISTS idx_agent_async_delegations_context_packet_expiry
    ON agent_async_delegations(status, context_packet_expires_at)
    WHERE context_packet_json IS NOT NULL;

COMMENT ON COLUMN agent_async_delegations.context_packet_json IS
    'Canonical signed child ContextPacket. Contains no signing secret or internal source storage fields.';
COMMENT ON COLUMN agent_async_delegations.context_packet_digest IS
    'SHA-256 digest of canonical context_packet_json used for restart/tamper detection.';
COMMENT ON COLUMN agent_async_delegations.context_packet_key_id IS
    'Non-secret key identifier used to select an active verification key after restart.';
