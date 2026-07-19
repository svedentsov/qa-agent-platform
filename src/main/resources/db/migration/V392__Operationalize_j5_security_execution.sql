CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE IF NOT EXISTS agent_workspace_security_execution_attempts
(
    request_id          UUID                     PRIMARY KEY,
    idempotency_key     VARCHAR(160)             NOT NULL,
    binding_hash        CHAR(64)                 NOT NULL,
    request_hash        CHAR(64)                 NOT NULL,
    request_json        JSONB                    NOT NULL,
    state               VARCHAR(32)              NOT NULL,
    provider            VARCHAR(80),
    external_project    VARCHAR(200),
    external_run_id     VARCHAR(240),
    handle_hash         CHAR(64),
    handle_json         JSONB,
    result_digest       CHAR(64),
    official_hash       CHAR(64),
    official_json       JSONB,
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at          TIMESTAMP WITH TIME ZONE NOT NULL,
    recorded_at         TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_workspace_security_execution_idempotency
        UNIQUE (binding_hash, idempotency_key),
    CONSTRAINT uq_workspace_security_execution_external_run
        UNIQUE (provider, external_project, external_run_id),
    CONSTRAINT chk_workspace_security_execution_state
        CHECK (state IN ('RESERVED', 'HANDLE_RECORDED', 'OFFICIAL_RECORDED')),
    CONSTRAINT chk_workspace_security_execution_hashes CHECK (
        binding_hash ~ '^[0-9a-f]{64}$'
        AND request_hash ~ '^[0-9a-f]{64}$'
        AND (handle_hash IS NULL OR handle_hash ~ '^[0-9a-f]{64}$')
        AND (result_digest IS NULL OR result_digest ~ '^[0-9a-f]{64}$')
        AND (official_hash IS NULL OR official_hash ~ '^[0-9a-f]{64}$')
    ),
    CONSTRAINT chk_workspace_security_execution_request_binding CHECK (
        request_json ->> 'requestId' = request_id::TEXT
        AND request_json ->> 'idempotencyKey' = idempotency_key
        AND request_json #>> '{binding,bindingHash}' = binding_hash
    ),
    CONSTRAINT chk_workspace_security_execution_handle_binding CHECK (
        handle_json IS NULL
        OR (
            handle_json ->> 'provider' = provider
            AND handle_json ->> 'project' = external_project
            AND handle_json ->> 'externalRunId' = external_run_id
            AND handle_json ->> 'requestBindingHash' = binding_hash
        )
    ),
    CONSTRAINT chk_workspace_security_execution_official_binding CHECK (
        official_json IS NULL
        OR (
            official_json #>> '{handle,provider}' = provider
            AND official_json #>> '{handle,project}' = external_project
            AND official_json #>> '{handle,externalRunId}' = external_run_id
            AND official_json #>> '{handle,requestBindingHash}' = binding_hash
            AND official_json #>> '{binding,bindingHash}' = binding_hash
            AND official_json ->> 'resultDigest' = result_digest
        )
    ),
    CONSTRAINT chk_workspace_security_execution_shape CHECK (
        (state = 'RESERVED'
            AND provider IS NULL AND external_project IS NULL AND external_run_id IS NULL
            AND handle_hash IS NULL AND handle_json IS NULL
            AND result_digest IS NULL AND official_hash IS NULL AND official_json IS NULL)
        OR
        (state = 'HANDLE_RECORDED'
            AND provider IS NOT NULL AND external_project IS NOT NULL AND external_run_id IS NOT NULL
            AND handle_hash IS NOT NULL AND handle_json IS NOT NULL
            AND result_digest IS NULL AND official_hash IS NULL AND official_json IS NULL)
        OR
        (state = 'OFFICIAL_RECORDED'
            AND provider IS NOT NULL AND external_project IS NOT NULL AND external_run_id IS NOT NULL
            AND handle_hash IS NOT NULL AND handle_json IS NOT NULL
            AND result_digest IS NOT NULL AND official_hash IS NOT NULL AND official_json IS NOT NULL)
    ),
    CONSTRAINT chk_workspace_security_execution_time CHECK (updated_at >= created_at)
);

CREATE INDEX IF NOT EXISTS idx_workspace_security_execution_recovery
    ON agent_workspace_security_execution_attempts(state, updated_at, request_id);

CREATE OR REPLACE FUNCTION guard_workspace_security_execution_attempt_transition()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'J5 security execution attempts cannot be deleted'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.request_id <> OLD.request_id
       OR NEW.idempotency_key <> OLD.idempotency_key
       OR NEW.binding_hash <> OLD.binding_hash
       OR NEW.request_hash <> OLD.request_hash
       OR NEW.request_json <> OLD.request_json
       OR NEW.created_at <> OLD.created_at
       OR NEW.recorded_at <> OLD.recorded_at THEN
        RAISE EXCEPTION 'J5 security execution reservation is immutable'
            USING ERRCODE = '23514';
    END IF;

    IF NOT (
        (OLD.state = 'RESERVED' AND NEW.state = 'HANDLE_RECORDED')
        OR (OLD.state = 'HANDLE_RECORDED' AND NEW.state = 'OFFICIAL_RECORDED')
    ) THEN
        RAISE EXCEPTION 'J5 security execution transition is invalid'
            USING ERRCODE = '23514';
    END IF;

    IF OLD.state = 'HANDLE_RECORDED'
       AND (NEW.provider <> OLD.provider
         OR NEW.external_project <> OLD.external_project
         OR NEW.external_run_id <> OLD.external_run_id
         OR NEW.handle_hash <> OLD.handle_hash
         OR NEW.handle_json <> OLD.handle_json) THEN
        RAISE EXCEPTION 'J5 security execution handle is immutable'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_workspace_security_execution_attempt_update
    ON agent_workspace_security_execution_attempts;
CREATE TRIGGER trg_workspace_security_execution_attempt_update
    BEFORE UPDATE ON agent_workspace_security_execution_attempts
    FOR EACH ROW EXECUTE FUNCTION guard_workspace_security_execution_attempt_transition();

DROP TRIGGER IF EXISTS trg_workspace_security_execution_attempt_delete
    ON agent_workspace_security_execution_attempts;
CREATE TRIGGER trg_workspace_security_execution_attempt_delete
    BEFORE DELETE ON agent_workspace_security_execution_attempts
    FOR EACH ROW EXECUTE FUNCTION guard_workspace_security_execution_attempt_transition();

CREATE OR REPLACE FUNCTION reserve_workspace_security_execution_attempt(
    p_request_id UUID,
    p_idempotency_key VARCHAR,
    p_binding_hash CHAR(64),
    p_request_hash CHAR(64),
    p_request_json JSONB,
    p_reserved_at TIMESTAMP WITH TIME ZONE
)
RETURNS TABLE(
    state VARCHAR,
    request_hash CHAR(64),
    request_json JSONB,
    handle_hash CHAR(64),
    handle_json JSONB,
    official_hash CHAR(64),
    official_json JSONB,
    created_at TIMESTAMP WITH TIME ZONE,
    updated_at TIMESTAMP WITH TIME ZONE
)
LANGUAGE plpgsql
AS $$
DECLARE
    existing agent_workspace_security_execution_attempts%ROWTYPE;
BEGIN
    IF p_request_id IS NULL OR p_request_json IS NULL OR p_reserved_at IS NULL
       OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL
       OR p_binding_hash !~ '^[0-9a-f]{64}$'
       OR p_request_hash !~ '^[0-9a-f]{64}$' THEN
        RAISE EXCEPTION 'J5 security execution reservation is incomplete'
            USING ERRCODE = '22023';
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(p_request_id::TEXT, 392));
    PERFORM pg_advisory_xact_lock(hashtextextended(
        p_binding_hash || ':' || BTRIM(p_idempotency_key), 392));

    SELECT item.* INTO existing
    FROM agent_workspace_security_execution_attempts item
    WHERE item.request_id = p_request_id
       OR (item.binding_hash = p_binding_hash
           AND item.idempotency_key = BTRIM(p_idempotency_key))
    FOR UPDATE;

    IF existing.request_id IS NULL THEN
        INSERT INTO agent_workspace_security_execution_attempts(
            request_id, idempotency_key, binding_hash, request_hash,
            request_json, state, created_at, updated_at
        ) VALUES (
            p_request_id, BTRIM(p_idempotency_key), p_binding_hash, p_request_hash,
            p_request_json, 'RESERVED', p_reserved_at, p_reserved_at
        );
        SELECT item.* INTO existing
        FROM agent_workspace_security_execution_attempts item
        WHERE item.request_id = p_request_id;
    ELSIF existing.request_id <> p_request_id
       OR existing.idempotency_key <> BTRIM(p_idempotency_key)
       OR existing.binding_hash <> p_binding_hash
       OR existing.request_hash <> p_request_hash
       OR existing.request_json <> p_request_json THEN
        RAISE EXCEPTION 'J5 security execution idempotency conflict'
            USING ERRCODE = '23505';
    END IF;

    RETURN QUERY SELECT existing.state, existing.request_hash, existing.request_json,
        existing.handle_hash, existing.handle_json, existing.official_hash,
        existing.official_json, existing.created_at, existing.updated_at;
END;
$$;

CREATE OR REPLACE FUNCTION record_workspace_security_execution_handle(
    p_request_id UUID,
    p_request_hash CHAR(64),
    p_binding_hash CHAR(64),
    p_provider VARCHAR,
    p_project VARCHAR,
    p_external_run_id VARCHAR,
    p_handle_hash CHAR(64),
    p_handle_json JSONB,
    p_recorded_at TIMESTAMP WITH TIME ZONE
)
RETURNS TABLE(
    state VARCHAR,
    request_hash CHAR(64),
    request_json JSONB,
    handle_hash CHAR(64),
    handle_json JSONB,
    official_hash CHAR(64),
    official_json JSONB,
    created_at TIMESTAMP WITH TIME ZONE,
    updated_at TIMESTAMP WITH TIME ZONE
)
LANGUAGE plpgsql
AS $$
DECLARE
    existing agent_workspace_security_execution_attempts%ROWTYPE;
BEGIN
    PERFORM pg_advisory_xact_lock(hashtextextended(p_request_id::TEXT, 392));
    SELECT item.* INTO existing
    FROM agent_workspace_security_execution_attempts item
    WHERE item.request_id = p_request_id
    FOR UPDATE;

    IF existing.request_id IS NULL THEN
        RAISE EXCEPTION 'J5 security execution reservation is missing'
            USING ERRCODE = '23503';
    ELSIF existing.request_hash <> p_request_hash
       OR existing.binding_hash <> p_binding_hash THEN
        RAISE EXCEPTION 'J5 security execution request binding mismatch'
            USING ERRCODE = '23514';
    ELSIF existing.state IN ('HANDLE_RECORDED', 'OFFICIAL_RECORDED') THEN
        IF existing.provider <> BTRIM(p_provider)
           OR existing.external_project <> BTRIM(p_project)
           OR existing.external_run_id <> BTRIM(p_external_run_id)
           OR existing.handle_hash <> p_handle_hash
           OR existing.handle_json <> p_handle_json THEN
            RAISE EXCEPTION 'J5 security execution handle replay mismatch'
                USING ERRCODE = '23505';
        END IF;
    ELSE
        UPDATE agent_workspace_security_execution_attempts item
        SET state = 'HANDLE_RECORDED',
            provider = BTRIM(p_provider),
            external_project = BTRIM(p_project),
            external_run_id = BTRIM(p_external_run_id),
            handle_hash = p_handle_hash,
            handle_json = p_handle_json,
            updated_at = p_recorded_at
        WHERE item.request_id = p_request_id;
        SELECT item.* INTO existing
        FROM agent_workspace_security_execution_attempts item
        WHERE item.request_id = p_request_id;
    END IF;

    RETURN QUERY SELECT existing.state, existing.request_hash, existing.request_json,
        existing.handle_hash, existing.handle_json, existing.official_hash,
        existing.official_json, existing.created_at, existing.updated_at;
END;
$$;

CREATE OR REPLACE FUNCTION record_workspace_security_execution_official(
    p_request_id UUID,
    p_request_hash CHAR(64),
    p_binding_hash CHAR(64),
    p_handle_hash CHAR(64),
    p_result_digest CHAR(64),
    p_official_hash CHAR(64),
    p_official_json JSONB,
    p_recorded_at TIMESTAMP WITH TIME ZONE
)
RETURNS TABLE(
    state VARCHAR,
    request_hash CHAR(64),
    request_json JSONB,
    handle_hash CHAR(64),
    handle_json JSONB,
    official_hash CHAR(64),
    official_json JSONB,
    created_at TIMESTAMP WITH TIME ZONE,
    updated_at TIMESTAMP WITH TIME ZONE
)
LANGUAGE plpgsql
AS $$
DECLARE
    existing agent_workspace_security_execution_attempts%ROWTYPE;
BEGIN
    PERFORM pg_advisory_xact_lock(hashtextextended(p_request_id::TEXT, 392));
    SELECT item.* INTO existing
    FROM agent_workspace_security_execution_attempts item
    WHERE item.request_id = p_request_id
    FOR UPDATE;

    IF existing.request_id IS NULL OR existing.state = 'RESERVED' THEN
        RAISE EXCEPTION 'J5 security execution handle is missing'
            USING ERRCODE = '23503';
    ELSIF existing.request_hash <> p_request_hash
       OR existing.binding_hash <> p_binding_hash
       OR existing.handle_hash <> p_handle_hash THEN
        RAISE EXCEPTION 'J5 security execution official binding mismatch'
            USING ERRCODE = '23514';
    ELSIF existing.state = 'OFFICIAL_RECORDED' THEN
        IF existing.result_digest <> p_result_digest
           OR existing.official_hash <> p_official_hash
           OR existing.official_json <> p_official_json THEN
            RAISE EXCEPTION 'J5 official result replay mismatch'
                USING ERRCODE = '23505';
        END IF;
    ELSE
        UPDATE agent_workspace_security_execution_attempts item
        SET state = 'OFFICIAL_RECORDED',
            result_digest = p_result_digest,
            official_hash = p_official_hash,
            official_json = p_official_json,
            updated_at = p_recorded_at
        WHERE item.request_id = p_request_id;
        SELECT item.* INTO existing
        FROM agent_workspace_security_execution_attempts item
        WHERE item.request_id = p_request_id;
    END IF;

    RETURN QUERY SELECT existing.state, existing.request_hash, existing.request_json,
        existing.handle_hash, existing.handle_json, existing.official_hash,
        existing.official_json, existing.created_at, existing.updated_at;
END;
$$;

REVOKE ALL ON FUNCTION reserve_workspace_security_execution_attempt(
    UUID, VARCHAR, CHAR, CHAR, JSONB, TIMESTAMP WITH TIME ZONE) FROM PUBLIC;
REVOKE ALL ON FUNCTION record_workspace_security_execution_handle(
    UUID, CHAR, CHAR, VARCHAR, VARCHAR, VARCHAR, CHAR, JSONB,
    TIMESTAMP WITH TIME ZONE) FROM PUBLIC;
REVOKE ALL ON FUNCTION record_workspace_security_execution_official(
    UUID, CHAR, CHAR, CHAR, CHAR, CHAR, JSONB, TIMESTAMP WITH TIME ZONE) FROM PUBLIC;

COMMENT ON TABLE agent_workspace_security_execution_attempts IS
    'J5 external-effect reservations, recoverable handles and exact official result rereads.';
