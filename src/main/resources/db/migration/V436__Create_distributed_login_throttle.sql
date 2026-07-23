-- Durable, multi-instance login throttling. Only keyed HMAC fingerprints are
-- persisted; usernames, email addresses and network addresses are never stored.

CREATE TABLE auth_login_throttle_capacity (
    id            SMALLINT PRIMARY KEY CHECK (id = 1),
    tracked_keys  BIGINT NOT NULL DEFAULT 0 CHECK (tracked_keys >= 0),
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);

INSERT INTO auth_login_throttle_capacity (id, tracked_keys)
VALUES (1, 0);

CREATE TABLE auth_login_throttle_states (
    scope             VARCHAR(24) NOT NULL,
    subject_hash      CHAR(64) NOT NULL,
    username_hash     CHAR(64),
    token_balance     DOUBLE PRECISION,
    last_refill_at    TIMESTAMPTZ,
    failure_count     BIGINT,
    last_failure_at   TIMESTAMPTZ,
    blocked_until     TIMESTAMPTZ,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    expires_at        TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (scope, subject_hash),
    CONSTRAINT auth_login_throttle_scope_check CHECK (
        scope IN ('IP_REQUEST', 'USERNAME_FAILURE', 'USER_IP_FAILURE')
    ),
    CONSTRAINT auth_login_throttle_subject_hash_check CHECK (
        subject_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT auth_login_throttle_username_hash_check CHECK (
        username_hash IS NULL OR username_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT auth_login_throttle_state_shape_check CHECK (
        (
            scope = 'IP_REQUEST'
            AND username_hash IS NULL
            AND token_balance IS NOT NULL AND token_balance >= 0
            AND last_refill_at IS NOT NULL
            AND failure_count IS NULL
            AND last_failure_at IS NULL
            AND blocked_until IS NULL
        ) OR (
            scope IN ('USERNAME_FAILURE', 'USER_IP_FAILURE')
            AND username_hash IS NOT NULL
            AND token_balance IS NULL
            AND last_refill_at IS NULL
            AND failure_count IS NOT NULL AND failure_count >= 0
            AND last_failure_at IS NOT NULL
        )
    )
);

CREATE INDEX idx_auth_login_throttle_expiry
    ON auth_login_throttle_states (expires_at);

CREATE INDEX idx_auth_login_throttle_username
    ON auth_login_throttle_states (username_hash)
    WHERE scope IN ('USERNAME_FAILURE', 'USER_IP_FAILURE');

CREATE OR REPLACE FUNCTION auth_login_throttle_count_inserted()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = pg_catalog, public
AS $$
DECLARE
    inserted_count BIGINT;
BEGIN
    SELECT count(*) INTO inserted_count FROM inserted_rows;
    IF inserted_count > 0 THEN
        UPDATE public.auth_login_throttle_capacity
           SET tracked_keys = tracked_keys + inserted_count,
               updated_at = clock_timestamp()
         WHERE id = 1;
    END IF;
    RETURN NULL;
END;
$$;

CREATE OR REPLACE FUNCTION auth_login_throttle_count_deleted()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = pg_catalog, public
AS $$
DECLARE
    deleted_count BIGINT;
BEGIN
    SELECT count(*) INTO deleted_count FROM deleted_rows;
    IF deleted_count > 0 THEN
        UPDATE public.auth_login_throttle_capacity
           SET tracked_keys = GREATEST(0, tracked_keys - deleted_count),
               updated_at = clock_timestamp()
         WHERE id = 1;
    END IF;
    RETURN NULL;
END;
$$;

CREATE TRIGGER trg_auth_login_throttle_count_inserted
AFTER INSERT ON auth_login_throttle_states
REFERENCING NEW TABLE AS inserted_rows
FOR EACH STATEMENT EXECUTE FUNCTION auth_login_throttle_count_inserted();

CREATE TRIGGER trg_auth_login_throttle_count_deleted
AFTER DELETE ON auth_login_throttle_states
REFERENCING OLD TABLE AS deleted_rows
FOR EACH STATEMENT EXECUTE FUNCTION auth_login_throttle_count_deleted();

DO $login_throttle_privileges$
BEGIN
    REVOKE ALL ON FUNCTION auth_login_throttle_count_inserted() FROM PUBLIC;
    REVOKE ALL ON FUNCTION auth_login_throttle_count_deleted() FROM PUBLIC;

    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT, UPDATE, DELETE
            ON TABLE auth_login_throttle_states TO qa_runtime;
        GRANT SELECT, UPDATE
            ON TABLE auth_login_throttle_capacity TO qa_runtime;
        REVOKE TRUNCATE
            ON TABLE auth_login_throttle_states, auth_login_throttle_capacity FROM qa_runtime;
    END IF;
END;
$login_throttle_privileges$;

COMMENT ON TABLE auth_login_throttle_states IS
    'Bounded login throttle state shared by all application replicas; contains only HMAC fingerprints.';
COMMENT ON COLUMN auth_login_throttle_states.username_hash IS
    'Keyed HMAC fingerprint used to reset every failure state for one login without storing the login.';
COMMENT ON TABLE auth_login_throttle_capacity IS
    'Serialized capacity guard that enforces the configured maximum number of tracked login keys.';
