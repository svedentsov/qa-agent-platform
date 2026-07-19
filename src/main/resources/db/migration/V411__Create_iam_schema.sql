-- Local identity and access management (IAM) schema.
-- Passwords and bootstrap credentials are intentionally not seeded by Flyway.

CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE iam_authorization_state (
    singleton_id    SMALLINT PRIMARY KEY DEFAULT 1,
    catalog_version BIGINT      NOT NULL DEFAULT 1,
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_iam_authorization_state_singleton CHECK (singleton_id = 1),
    CONSTRAINT ck_iam_authorization_state_version CHECK (catalog_version > 0)
);

INSERT INTO iam_authorization_state (singleton_id, catalog_version)
VALUES (1, 1);

CREATE TABLE iam_users (
    id                              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    account_type                    VARCHAR(16)  NOT NULL DEFAULT 'HUMAN',
    identity_source                 VARCHAR(16)  NOT NULL DEFAULT 'LOCAL',
    username                        VARCHAR(100) NOT NULL,
    normalized_username             VARCHAR(100) NOT NULL,
    email                           VARCHAR(320),
    normalized_email                VARCHAR(320),
    display_name                    VARCHAR(200) NOT NULL,
    password_hash                   VARCHAR(500),
    status                          VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE',
    interactive_login_allowed       BOOLEAN      NOT NULL DEFAULT TRUE,
    must_change_password            BOOLEAN      NOT NULL DEFAULT FALSE,
    temporary_credential_expires_at TIMESTAMPTZ,
    temporary_credential_used_at    TIMESTAMPTZ,
    security_version                BIGINT       NOT NULL DEFAULT 1,
    credential_changed_at           TIMESTAMPTZ,
    last_login_at                   TIMESTAMPTZ,
    last_activity_at                TIMESTAMPTZ,
    created_at                      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at                      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    created_by                      UUID,
    updated_by                      UUID,
    version                         BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT uq_iam_users_normalized_username UNIQUE (normalized_username),
    CONSTRAINT ck_iam_users_account_type CHECK (account_type IN ('HUMAN', 'SERVICE')),
    CONSTRAINT ck_iam_users_identity_source CHECK (identity_source IN ('LOCAL', 'EXTERNAL', 'SERVICE')),
    CONSTRAINT ck_iam_users_status CHECK (status IN ('ACTIVE', 'DISABLED', 'LOCKED')),
    CONSTRAINT ck_iam_users_username_not_blank CHECK (btrim(username) <> ''),
    CONSTRAINT ck_iam_users_normalized_username CHECK (
        normalized_username = lower(btrim(normalized_username))
        AND normalized_username !~ '[[:space:][:cntrl:]]'
    ),
    CONSTRAINT ck_iam_users_email_pair CHECK (
        (email IS NULL AND normalized_email IS NULL)
        OR (email IS NOT NULL AND normalized_email IS NOT NULL
            AND normalized_email = lower(btrim(normalized_email)))
    ),
    CONSTRAINT ck_iam_users_display_name_not_blank CHECK (btrim(display_name) <> ''),
    CONSTRAINT ck_iam_users_local_password CHECK (
        identity_source <> 'LOCAL' OR (password_hash IS NOT NULL AND btrim(password_hash) <> '')
    ),
    CONSTRAINT ck_iam_users_interactive_identity CHECK (
        NOT interactive_login_allowed
        OR (account_type = 'HUMAN' AND identity_source IN ('LOCAL', 'EXTERNAL'))
    ),
    CONSTRAINT ck_iam_users_service_non_interactive CHECK (
        account_type <> 'SERVICE' OR NOT interactive_login_allowed
    ),
    CONSTRAINT ck_iam_users_temporary_credential CHECK (
        temporary_credential_used_at IS NULL
        OR temporary_credential_expires_at IS NOT NULL
    ),
    CONSTRAINT ck_iam_users_security_version CHECK (security_version > 0),
    CONSTRAINT ck_iam_users_version CHECK (version >= 0)
);

CREATE UNIQUE INDEX uq_iam_users_normalized_email
    ON iam_users (normalized_email)
    WHERE normalized_email IS NOT NULL;
CREATE INDEX ix_iam_users_status ON iam_users (status);
CREATE INDEX ix_iam_users_account_type ON iam_users (account_type);
CREATE INDEX ix_iam_users_last_activity ON iam_users (last_activity_at DESC NULLS LAST);

CREATE OR REPLACE FUNCTION iam_validate_login_identifier_namespace()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    conflicting_user UUID;
    login_identifier TEXT;
BEGIN
    -- Separate username/email unique indexes do not prevent a username in one
    -- row from equaling an email in another. Lock every new identifier in a
    -- deterministic order so concurrent cross-column inserts cannot race.
    FOR login_identifier IN
        SELECT DISTINCT identifier
          FROM unnest(ARRAY[NEW.normalized_username, NEW.normalized_email]) AS identifier
         WHERE identifier IS NOT NULL
         ORDER BY identifier
    LOOP
        PERFORM pg_advisory_xact_lock(hashtext('iam:login:' || login_identifier));
    END LOOP;

    SELECT u.id INTO conflicting_user
      FROM iam_users u
     WHERE u.id IS DISTINCT FROM NEW.id
       AND (
           u.normalized_username IN (NEW.normalized_username, NEW.normalized_email)
           OR u.normalized_email IN (NEW.normalized_username, NEW.normalized_email)
       )
     LIMIT 1;

    IF conflicting_user IS NOT NULL THEN
        RAISE EXCEPTION 'login identifier is already used by another account' USING ERRCODE = '23505';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_iam_users_login_identifier_namespace
BEFORE INSERT OR UPDATE OF normalized_username, normalized_email ON iam_users
FOR EACH ROW EXECUTE FUNCTION iam_validate_login_identifier_namespace();

CREATE TABLE iam_roles (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code             VARCHAR(64)  NOT NULL,
    name             VARCHAR(160) NOT NULL,
    description      TEXT,
    is_system        BOOLEAN      NOT NULL DEFAULT FALSE,
    is_default       BOOLEAN      NOT NULL DEFAULT FALSE,
    is_editable      BOOLEAN      NOT NULL DEFAULT TRUE,
    is_archived      BOOLEAN      NOT NULL DEFAULT FALSE,
    security_version BIGINT       NOT NULL DEFAULT 1,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    version          BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT uq_iam_roles_code UNIQUE (code),
    CONSTRAINT ck_iam_roles_code CHECK (code ~ '^[A-Z][A-Z0-9_]{1,63}$'),
    CONSTRAINT ck_iam_roles_name_not_blank CHECK (btrim(name) <> ''),
    CONSTRAINT ck_iam_roles_security_version CHECK (security_version > 0),
    CONSTRAINT ck_iam_roles_version CHECK (version >= 0),
    CONSTRAINT ck_iam_roles_archived_default CHECK (NOT (is_archived AND is_default))
);

CREATE UNIQUE INDEX uq_iam_roles_single_default
    ON iam_roles (is_default)
    WHERE is_default AND NOT is_archived;

CREATE TABLE iam_permissions (
    id                   UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code                 VARCHAR(100) NOT NULL,
    category             VARCHAR(80)  NOT NULL,
    name                 VARCHAR(180) NOT NULL,
    description          TEXT,
    risk_level           VARCHAR(16)  NOT NULL DEFAULT 'LOW',
    audience             VARCHAR(16)  NOT NULL,
    grant_policy         VARCHAR(24)  NOT NULL,
    direct_grant_allowed BOOLEAN      NOT NULL DEFAULT FALSE,
    display_order        INTEGER      NOT NULL DEFAULT 0,
    enabled              BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_iam_permissions_code UNIQUE (code),
    CONSTRAINT ck_iam_permissions_code CHECK (code ~ '^[A-Z][A-Z0-9_]{2,99}$'),
    CONSTRAINT ck_iam_permissions_category CHECK (btrim(category) <> ''),
    CONSTRAINT ck_iam_permissions_name CHECK (btrim(name) <> ''),
    CONSTRAINT ck_iam_permissions_risk CHECK (risk_level IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    CONSTRAINT ck_iam_permissions_audience CHECK (audience IN ('HUMAN', 'SERVICE', 'INTERNAL')),
    CONSTRAINT ck_iam_permissions_grant_policy CHECK (
        grant_policy IN ('BASELINE', 'ASSIGNABLE', 'ADMIN_ONLY', 'NON_ASSIGNABLE')
    ),
    CONSTRAINT ck_iam_permissions_direct_policy CHECK (
        NOT direct_grant_allowed
        OR (audience = 'HUMAN' AND grant_policy = 'ASSIGNABLE')
    )
);

CREATE INDEX ix_iam_permissions_catalog
    ON iam_permissions (enabled, audience, category, display_order, code);

CREATE TABLE iam_permission_dependencies (
    permission_id          UUID        NOT NULL REFERENCES iam_permissions(id) ON DELETE RESTRICT,
    required_permission_id UUID        NOT NULL REFERENCES iam_permissions(id) ON DELETE RESTRICT,
    created_at             TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (permission_id, required_permission_id),
    CONSTRAINT ck_iam_permission_dependency_not_self CHECK (permission_id <> required_permission_id)
);

CREATE INDEX ix_iam_permission_dependencies_required
    ON iam_permission_dependencies (required_permission_id);

CREATE TABLE iam_role_permissions (
    role_id       UUID        NOT NULL REFERENCES iam_roles(id) ON DELETE RESTRICT,
    permission_id UUID        NOT NULL REFERENCES iam_permissions(id) ON DELETE RESTRICT,
    assigned_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    assigned_by   UUID,
    reason        VARCHAR(500),
    PRIMARY KEY (role_id, permission_id)
);

CREATE INDEX ix_iam_role_permissions_permission
    ON iam_role_permissions (permission_id);

CREATE TABLE iam_user_roles (
    user_id     UUID        NOT NULL REFERENCES iam_users(id) ON DELETE RESTRICT,
    role_id     UUID        NOT NULL REFERENCES iam_roles(id) ON DELETE RESTRICT,
    assigned_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    assigned_by UUID,
    reason      VARCHAR(500),
    PRIMARY KEY (user_id, role_id)
);

CREATE INDEX ix_iam_user_roles_role ON iam_user_roles (role_id);

CREATE TABLE iam_user_permissions (
    user_id       UUID        NOT NULL REFERENCES iam_users(id) ON DELETE RESTRICT,
    permission_id UUID        NOT NULL REFERENCES iam_permissions(id) ON DELETE RESTRICT,
    assigned_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    assigned_by   UUID,
    reason        VARCHAR(500),
    PRIMARY KEY (user_id, permission_id)
);

CREATE INDEX ix_iam_user_permissions_permission
    ON iam_user_permissions (permission_id);

CREATE TABLE iam_security_audit_events (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    occurred_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    event_type        VARCHAR(100) NOT NULL,
    outcome           VARCHAR(16)  NOT NULL DEFAULT 'SUCCESS',
    actor_user_id     UUID,
    actor_username    VARCHAR(100),
    actor_type        VARCHAR(16)  NOT NULL DEFAULT 'HUMAN',
    target_type       VARCHAR(40),
    target_id         UUID,
    target_identifier VARCHAR(200),
    reason            VARCHAR(1000),
    correlation_id    VARCHAR(100),
    remote_address    VARCHAR(64),
    metadata          JSONB        NOT NULL DEFAULT '{}'::jsonb,
    CONSTRAINT ck_iam_audit_event_type CHECK (btrim(event_type) <> ''),
    CONSTRAINT ck_iam_audit_outcome CHECK (outcome IN ('SUCCESS', 'DENIED', 'FAILURE')),
    CONSTRAINT ck_iam_audit_actor_type CHECK (actor_type IN ('HUMAN', 'SERVICE', 'SYSTEM', 'RECOVERY')),
    CONSTRAINT ck_iam_audit_metadata_object CHECK (jsonb_typeof(metadata) = 'object')
);

CREATE INDEX ix_iam_audit_occurred_at ON iam_security_audit_events (occurred_at DESC);
CREATE INDEX ix_iam_audit_actor ON iam_security_audit_events (actor_user_id, occurred_at DESC);
CREATE INDEX ix_iam_audit_target ON iam_security_audit_events (target_type, target_id, occurred_at DESC);
CREATE INDEX ix_iam_audit_event_type ON iam_security_audit_events (event_type, occurred_at DESC);

CREATE OR REPLACE FUNCTION iam_touch_user()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    material_change BOOLEAN;
BEGIN
    material_change :=
        NEW.account_type IS DISTINCT FROM OLD.account_type
        OR NEW.identity_source IS DISTINCT FROM OLD.identity_source
        OR NEW.username IS DISTINCT FROM OLD.username
        OR NEW.normalized_username IS DISTINCT FROM OLD.normalized_username
        OR NEW.email IS DISTINCT FROM OLD.email
        OR NEW.normalized_email IS DISTINCT FROM OLD.normalized_email
        OR NEW.display_name IS DISTINCT FROM OLD.display_name
        OR NEW.password_hash IS DISTINCT FROM OLD.password_hash
        OR NEW.status IS DISTINCT FROM OLD.status
        OR NEW.interactive_login_allowed IS DISTINCT FROM OLD.interactive_login_allowed
        OR NEW.must_change_password IS DISTINCT FROM OLD.must_change_password
        OR NEW.temporary_credential_expires_at IS DISTINCT FROM OLD.temporary_credential_expires_at
        OR NEW.security_version IS DISTINCT FROM OLD.security_version
        OR NEW.credential_changed_at IS DISTINCT FROM OLD.credential_changed_at
        OR NEW.created_by IS DISTINCT FROM OLD.created_by
        OR NEW.updated_by IS DISTINCT FROM OLD.updated_by;

    IF material_change THEN
        NEW.updated_at := now();
        NEW.version := OLD.version + 1;
    ELSE
        NEW.updated_at := OLD.updated_at;
        NEW.version := OLD.version;
    END IF;

    IF NEW.security_version = OLD.security_version
       AND (
           NEW.status IS DISTINCT FROM OLD.status
           OR NEW.password_hash IS DISTINCT FROM OLD.password_hash
           OR NEW.must_change_password IS DISTINCT FROM OLD.must_change_password
           OR NEW.temporary_credential_expires_at IS DISTINCT FROM OLD.temporary_credential_expires_at
           OR NEW.interactive_login_allowed IS DISTINCT FROM OLD.interactive_login_allowed
           OR NEW.account_type IS DISTINCT FROM OLD.account_type
           OR NEW.identity_source IS DISTINCT FROM OLD.identity_source
           OR NEW.username IS DISTINCT FROM OLD.username
           OR NEW.normalized_username IS DISTINCT FROM OLD.normalized_username
           OR NEW.email IS DISTINCT FROM OLD.email
           OR NEW.normalized_email IS DISTINCT FROM OLD.normalized_email
       )
    THEN
        NEW.security_version := OLD.security_version + 1;
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_iam_users_touch
BEFORE UPDATE ON iam_users
FOR EACH ROW EXECUTE FUNCTION iam_touch_user();

CREATE OR REPLACE FUNCTION iam_touch_role()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    NEW.updated_at := now();
    NEW.version := OLD.version + 1;
    IF NEW.security_version = OLD.security_version
       AND (
           NEW.code IS DISTINCT FROM OLD.code
           OR NEW.is_archived IS DISTINCT FROM OLD.is_archived
           OR NEW.is_editable IS DISTINCT FROM OLD.is_editable
       )
    THEN
        NEW.security_version := OLD.security_version + 1;
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_iam_roles_touch
BEFORE UPDATE ON iam_roles
FOR EACH ROW EXECUTE FUNCTION iam_touch_role();

CREATE OR REPLACE FUNCTION iam_protect_system_role()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE' AND OLD.is_system THEN
        RAISE EXCEPTION 'system role % cannot be deleted', OLD.code USING ERRCODE = '23514';
    END IF;
    IF TG_OP = 'UPDATE' AND OLD.is_system THEN
        IF NEW.code IS DISTINCT FROM OLD.code OR NOT NEW.is_system THEN
            RAISE EXCEPTION 'system role identity cannot be changed' USING ERRCODE = '23514';
        END IF;
        IF OLD.code = 'ADMIN' AND (NEW.is_archived OR NEW.is_editable) THEN
            RAISE EXCEPTION 'ADMIN role cannot be archived or made editable' USING ERRCODE = '23514';
        END IF;
        IF OLD.code = 'USER' AND (NEW.is_archived OR NOT NEW.is_default) THEN
            RAISE EXCEPTION 'USER role must remain the active default role' USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN COALESCE(NEW, OLD);
END;
$$;

CREATE TRIGGER trg_iam_roles_protect_system
BEFORE UPDATE OR DELETE ON iam_roles
FOR EACH ROW EXECUTE FUNCTION iam_protect_system_role();

CREATE OR REPLACE FUNCTION iam_validate_permission_dependency()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    source_audience VARCHAR(16);
    source_policy   VARCHAR(24);
    target_audience VARCHAR(16);
    target_policy   VARCHAR(24);
    cycle_found     BOOLEAN;
BEGIN
    SELECT audience, grant_policy
      INTO source_audience, source_policy
      FROM iam_permissions WHERE id = NEW.permission_id;
    SELECT audience, grant_policy
      INTO target_audience, target_policy
      FROM iam_permissions WHERE id = NEW.required_permission_id;

    IF source_audience = 'HUMAN' AND source_policy = 'ASSIGNABLE'
       AND NOT (target_audience = 'HUMAN' AND target_policy IN ('ASSIGNABLE', 'BASELINE'))
    THEN
        RAISE EXCEPTION 'assignable human permission cannot depend on privileged/non-human permission'
            USING ERRCODE = '23514';
    END IF;

    WITH RECURSIVE dependency_path(permission_id) AS (
        SELECT NEW.required_permission_id
        UNION
        SELECT d.required_permission_id
          FROM iam_permission_dependencies d
          JOIN dependency_path p ON p.permission_id = d.permission_id
    )
    SELECT EXISTS (
        SELECT 1 FROM dependency_path WHERE permission_id = NEW.permission_id
    ) INTO cycle_found;

    IF cycle_found THEN
        RAISE EXCEPTION 'permission dependency cycle is not allowed' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_iam_permission_dependencies_validate
BEFORE INSERT OR UPDATE ON iam_permission_dependencies
FOR EACH ROW EXECUTE FUNCTION iam_validate_permission_dependency();

CREATE OR REPLACE FUNCTION iam_validate_role_permission()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    role_code       VARCHAR(64);
    role_default    BOOLEAN;
    permission_aud VARCHAR(16);
    permission_pol VARCHAR(24);
BEGIN
    SELECT code, is_default INTO role_code, role_default
      FROM iam_roles WHERE id = NEW.role_id AND NOT is_archived;
    SELECT audience, grant_policy INTO permission_aud, permission_pol
      FROM iam_permissions WHERE id = NEW.permission_id AND enabled;

    IF role_code IS NULL OR permission_aud IS NULL THEN
        RAISE EXCEPTION 'role and permission must be active' USING ERRCODE = '23514';
    END IF;
    IF role_code = 'ADMIN' THEN
        RAISE EXCEPTION 'ADMIN permissions are provided by the human wildcard' USING ERRCODE = '23514';
    END IF;
    IF permission_aud <> 'HUMAN'
       OR NOT (
           permission_pol = 'ASSIGNABLE'
           OR (permission_pol = 'BASELINE' AND role_default)
       )
    THEN
        RAISE EXCEPTION 'permission is not assignable to this human role' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_iam_role_permissions_validate
BEFORE INSERT OR UPDATE ON iam_role_permissions
FOR EACH ROW EXECUTE FUNCTION iam_validate_role_permission();

CREATE OR REPLACE FUNCTION iam_validate_direct_permission()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    human_user      BOOLEAN;
    permission_ok  BOOLEAN;
BEGIN
    SELECT account_type = 'HUMAN' INTO human_user
      FROM iam_users WHERE id = NEW.user_id;
    SELECT audience = 'HUMAN'
           AND grant_policy = 'ASSIGNABLE'
           AND direct_grant_allowed
           AND enabled
      INTO permission_ok
      FROM iam_permissions WHERE id = NEW.permission_id;

    IF NOT COALESCE(human_user, FALSE) OR NOT COALESCE(permission_ok, FALSE) THEN
        RAISE EXCEPTION 'permission is not allowed as a direct human grant' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_iam_user_permissions_validate
BEFORE INSERT OR UPDATE ON iam_user_permissions
FOR EACH ROW EXECUTE FUNCTION iam_validate_direct_permission();

CREATE OR REPLACE FUNCTION iam_validate_user_role_assignment()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    human_user BOOLEAN;
    active_role BOOLEAN;
BEGIN
    SELECT account_type = 'HUMAN'
      INTO human_user
      FROM iam_users
     WHERE id = NEW.user_id;
    SELECT NOT is_archived
      INTO active_role
      FROM iam_roles
     WHERE id = NEW.role_id;

    IF NOT COALESCE(human_user, FALSE) OR NOT COALESCE(active_role, FALSE) THEN
        RAISE EXCEPTION 'only active roles can be assigned to a human user' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_iam_user_roles_validate
BEFORE INSERT OR UPDATE ON iam_user_roles
FOR EACH ROW EXECUTE FUNCTION iam_validate_user_role_assignment();

CREATE OR REPLACE FUNCTION iam_assert_active_human_has_role(candidate_user_id UUID)
RETURNS VOID
LANGUAGE plpgsql
AS $$
DECLARE
    role_missing BOOLEAN;
BEGIN
    SELECT EXISTS (
        SELECT 1
          FROM iam_users u
         WHERE u.id = candidate_user_id
           AND u.status = 'ACTIVE'
           AND u.account_type = 'HUMAN'
    ) AND NOT EXISTS (
        SELECT 1
          FROM iam_user_roles ur
          JOIN iam_roles r ON r.id = ur.role_id
         WHERE ur.user_id = candidate_user_id
           AND NOT r.is_archived
    ) INTO role_missing;

    IF role_missing THEN
        RAISE EXCEPTION 'an active human user must have at least one active role' USING ERRCODE = '23514';
    END IF;
END;
$$;

CREATE OR REPLACE FUNCTION iam_guard_active_human_roles()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_TABLE_NAME = 'iam_users' THEN
        PERFORM iam_assert_active_human_has_role(NEW.id);
        RETURN NEW;
    END IF;

    IF TG_OP IN ('DELETE', 'UPDATE') THEN
        PERFORM iam_assert_active_human_has_role(OLD.user_id);
    END IF;
    IF TG_OP IN ('INSERT', 'UPDATE')
       AND (TG_OP <> 'UPDATE' OR NEW.user_id IS DISTINCT FROM OLD.user_id)
    THEN
        PERFORM iam_assert_active_human_has_role(NEW.user_id);
    END IF;
    RETURN COALESCE(NEW, OLD);
END;
$$;

CREATE CONSTRAINT TRIGGER trg_iam_users_require_active_role
AFTER INSERT OR UPDATE ON iam_users
DEFERRABLE INITIALLY DEFERRED
FOR EACH ROW EXECUTE FUNCTION iam_guard_active_human_roles();

CREATE CONSTRAINT TRIGGER trg_iam_user_roles_require_active_role
AFTER INSERT OR UPDATE OR DELETE ON iam_user_roles
DEFERRABLE INITIALLY DEFERRED
FOR EACH ROW EXECUTE FUNCTION iam_guard_active_human_roles();

CREATE OR REPLACE FUNCTION iam_guard_archived_role_assignments()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    stranded_user UUID;
BEGIN
    IF NEW.is_archived AND NOT OLD.is_archived THEN
        SELECT u.id INTO stranded_user
          FROM iam_users u
          JOIN iam_user_roles changed_role ON changed_role.user_id = u.id
         WHERE changed_role.role_id = NEW.id
           AND u.status = 'ACTIVE'
           AND u.account_type = 'HUMAN'
           AND NOT EXISTS (
               SELECT 1
                 FROM iam_user_roles remaining
                 JOIN iam_roles r ON r.id = remaining.role_id
                WHERE remaining.user_id = u.id
                  AND NOT r.is_archived
           )
         LIMIT 1;
        IF stranded_user IS NOT NULL THEN
            RAISE EXCEPTION 'archiving the role would leave an active human without an active role'
                USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;

CREATE CONSTRAINT TRIGGER trg_iam_roles_guard_active_assignments
AFTER UPDATE ON iam_roles
DEFERRABLE INITIALLY DEFERRED
FOR EACH ROW EXECUTE FUNCTION iam_guard_archived_role_assignments();

CREATE OR REPLACE FUNCTION iam_bump_user_security_version()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP IN ('DELETE', 'UPDATE') THEN
        UPDATE iam_users SET security_version = security_version + 1 WHERE id = OLD.user_id;
    END IF;
    IF TG_OP IN ('INSERT', 'UPDATE')
       AND (TG_OP <> 'UPDATE' OR NEW.user_id IS DISTINCT FROM OLD.user_id)
    THEN
        UPDATE iam_users SET security_version = security_version + 1 WHERE id = NEW.user_id;
    END IF;
    RETURN COALESCE(NEW, OLD);
END;
$$;

CREATE TRIGGER trg_iam_user_roles_bump_security
AFTER INSERT OR UPDATE OR DELETE ON iam_user_roles
FOR EACH ROW EXECUTE FUNCTION iam_bump_user_security_version();

CREATE TRIGGER trg_iam_user_permissions_bump_security
AFTER INSERT OR UPDATE OR DELETE ON iam_user_permissions
FOR EACH ROW EXECUTE FUNCTION iam_bump_user_security_version();

CREATE OR REPLACE FUNCTION iam_bump_role_security_version()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP IN ('DELETE', 'UPDATE') THEN
        UPDATE iam_roles SET security_version = security_version + 1 WHERE id = OLD.role_id;
    END IF;
    IF TG_OP IN ('INSERT', 'UPDATE')
       AND (TG_OP <> 'UPDATE' OR NEW.role_id IS DISTINCT FROM OLD.role_id)
    THEN
        UPDATE iam_roles SET security_version = security_version + 1 WHERE id = NEW.role_id;
    END IF;
    RETURN COALESCE(NEW, OLD);
END;
$$;

CREATE TRIGGER trg_iam_role_permissions_bump_security
AFTER INSERT OR UPDATE OR DELETE ON iam_role_permissions
FOR EACH ROW EXECUTE FUNCTION iam_bump_role_security_version();

CREATE OR REPLACE FUNCTION iam_bump_catalog_version()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    UPDATE iam_authorization_state
       SET catalog_version = catalog_version + 1,
           updated_at = now()
     WHERE singleton_id = 1;
    RETURN COALESCE(NEW, OLD);
END;
$$;

CREATE TRIGGER trg_iam_permissions_bump_catalog
AFTER INSERT OR UPDATE OR DELETE ON iam_permissions
FOR EACH ROW EXECUTE FUNCTION iam_bump_catalog_version();

CREATE TRIGGER trg_iam_permission_dependencies_bump_catalog
AFTER INSERT OR UPDATE OR DELETE ON iam_permission_dependencies
FOR EACH ROW EXECUTE FUNCTION iam_bump_catalog_version();

CREATE OR REPLACE FUNCTION iam_guard_last_admin_user()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    was_active_admin BOOLEAN;
    remains_active   BOOLEAN;
    other_admins     BIGINT;
BEGIN
    IF TG_OP = 'UPDATE' THEN
        remains_active := NEW.status = 'ACTIVE'
            AND NEW.account_type = 'HUMAN'
            AND NEW.interactive_login_allowed;
        IF remains_active THEN
            RETURN NEW;
        END IF;
    END IF;

    SELECT EXISTS (
        SELECT 1
          FROM iam_user_roles ur
          JOIN iam_roles r ON r.id = ur.role_id
         WHERE ur.user_id = OLD.id AND r.code = 'ADMIN' AND NOT r.is_archived
    ) INTO was_active_admin;

    IF was_active_admin AND OLD.status = 'ACTIVE'
       AND OLD.account_type = 'HUMAN' AND OLD.interactive_login_allowed
    THEN
        PERFORM pg_advisory_xact_lock(hashtext('iam:last-active-admin'));
        SELECT count(*) INTO other_admins
          FROM iam_users u
          JOIN iam_user_roles ur ON ur.user_id = u.id
          JOIN iam_roles r ON r.id = ur.role_id
         WHERE r.code = 'ADMIN' AND NOT r.is_archived
           AND u.id <> OLD.id
           AND u.status = 'ACTIVE'
           AND u.account_type = 'HUMAN'
           AND u.interactive_login_allowed;
        IF other_admins = 0 THEN
            RAISE EXCEPTION 'at least one active administrator is required' USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN COALESCE(NEW, OLD);
END;
$$;

CREATE TRIGGER trg_iam_users_guard_last_admin
BEFORE UPDATE OF status, account_type, interactive_login_allowed OR DELETE ON iam_users
FOR EACH ROW EXECUTE FUNCTION iam_guard_last_admin_user();

CREATE OR REPLACE FUNCTION iam_guard_last_admin_membership()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    old_is_admin BOOLEAN;
    user_active  BOOLEAN;
    other_admins BIGINT;
BEGIN
    SELECT code = 'ADMIN' INTO old_is_admin FROM iam_roles WHERE id = OLD.role_id;
    IF NOT COALESCE(old_is_admin, FALSE) THEN
        RETURN COALESCE(NEW, OLD);
    END IF;
    IF TG_OP = 'UPDATE' AND NEW.role_id = OLD.role_id AND NEW.user_id = OLD.user_id THEN
        RETURN NEW;
    END IF;

    SELECT status = 'ACTIVE' AND account_type = 'HUMAN' AND interactive_login_allowed
      INTO user_active FROM iam_users WHERE id = OLD.user_id;
    IF COALESCE(user_active, FALSE) THEN
        PERFORM pg_advisory_xact_lock(hashtext('iam:last-active-admin'));
        SELECT count(*) INTO other_admins
          FROM iam_users u
          JOIN iam_user_roles ur ON ur.user_id = u.id
          JOIN iam_roles r ON r.id = ur.role_id
         WHERE r.code = 'ADMIN' AND NOT r.is_archived
           AND u.id <> OLD.user_id
           AND u.status = 'ACTIVE'
           AND u.account_type = 'HUMAN'
           AND u.interactive_login_allowed;
        IF other_admins = 0 THEN
            RAISE EXCEPTION 'at least one active administrator is required' USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN COALESCE(NEW, OLD);
END;
$$;

CREATE TRIGGER trg_iam_user_roles_guard_last_admin
BEFORE UPDATE OR DELETE ON iam_user_roles
FOR EACH ROW EXECUTE FUNCTION iam_guard_last_admin_membership();

CREATE OR REPLACE FUNCTION iam_reject_audit_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'IAM security audit events are append-only' USING ERRCODE = '55000';
END;
$$;

CREATE TRIGGER trg_iam_audit_append_only
BEFORE UPDATE OR DELETE ON iam_security_audit_events
FOR EACH ROW EXECUTE FUNCTION iam_reject_audit_mutation();

COMMENT ON TABLE iam_users IS 'Local and service identities; browser login is limited to active interactive HUMAN identities.';
COMMENT ON COLUMN iam_users.security_version IS 'Revocation counter included in the authorization stamp.';
COMMENT ON TABLE iam_roles IS 'Database-backed roles; ADMIN and USER are protected system roles.';
COMMENT ON COLUMN iam_roles.security_version IS 'Changes when role semantics or grants change.';
COMMENT ON TABLE iam_security_audit_events IS 'Append-only IAM audit trail. Runtime retention must use a separately controlled database role.';
