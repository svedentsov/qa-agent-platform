-- Durable, revocable local-IAM project scope. Membership changes invalidate
-- local authorization stamps and are projected to the canonical Audit stream.

CREATE TABLE project_memberships
(
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    user_id UUID NOT NULL REFERENCES iam_users(id) ON DELETE RESTRICT,
    granted_by UUID NOT NULL REFERENCES iam_users(id) ON DELETE RESTRICT,
    grant_reason VARCHAR(500) NOT NULL,
    granted_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    revoked_at TIMESTAMPTZ,
    revoked_by UUID REFERENCES iam_users(id) ON DELETE RESTRICT,
    revocation_reason VARCHAR(500),
    revision BIGINT NOT NULL DEFAULT 1,

    CONSTRAINT uq_project_membership_scope UNIQUE (id, project_id, user_id),
    CONSTRAINT ck_project_membership_reason CHECK (btrim(grant_reason) <> ''),
    CONSTRAINT ck_project_membership_revision CHECK (revision > 0),
    CONSTRAINT ck_project_membership_revocation CHECK (
        (
            revoked_at IS NULL
            AND revoked_by IS NULL
            AND revocation_reason IS NULL
            AND revision = 1
        ) OR (
            revoked_at IS NOT NULL
            AND revoked_by IS NOT NULL
            AND revocation_reason IS NOT NULL
            AND btrim(revocation_reason) <> ''
            AND revoked_at >= granted_at
            AND revision = 2
        )
    )
);

CREATE UNIQUE INDEX uq_project_memberships_active
    ON project_memberships(project_id, user_id)
    WHERE revoked_at IS NULL;

CREATE INDEX ix_project_memberships_user_active
    ON project_memberships(user_id, project_id)
    WHERE revoked_at IS NULL;

CREATE INDEX ix_project_memberships_project_history
    ON project_memberships(project_id, granted_at DESC, id);

CREATE FUNCTION validate_project_membership_target()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.revoked_at IS NOT NULL
       OR NEW.revoked_by IS NOT NULL
       OR NEW.revocation_reason IS NOT NULL
       OR NEW.revision <> 1 THEN
        RAISE EXCEPTION 'Project membership must be inserted as an active grant'
            USING ERRCODE = '23514';
    END IF;
    IF NOT EXISTS (
        SELECT 1
          FROM iam_users target
         WHERE target.id = NEW.user_id
           AND target.account_type = 'HUMAN'
           AND target.identity_source = 'LOCAL'
           AND target.status = 'ACTIVE'
           AND target.interactive_login_allowed
    ) THEN
        RAISE EXCEPTION 'Project membership target must be an active LOCAL HUMAN'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION guard_project_membership_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.revoked_at IS NOT NULL THEN
        RAISE EXCEPTION 'Revoked project membership is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.user_id IS DISTINCT FROM OLD.user_id
       OR NEW.granted_by IS DISTINCT FROM OLD.granted_by
       OR NEW.grant_reason IS DISTINCT FROM OLD.grant_reason
       OR NEW.granted_at IS DISTINCT FROM OLD.granted_at THEN
        RAISE EXCEPTION 'Project membership grant identity is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.revoked_at IS NULL
       OR NEW.revoked_by IS NULL
       OR NEW.revocation_reason IS NULL
       OR btrim(NEW.revocation_reason) = ''
       OR NEW.revision <> OLD.revision + 1 THEN
        RAISE EXCEPTION 'Project membership update must be a single fenced revoke'
            USING ERRCODE = '40001';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION reject_project_membership_delete()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'Project membership history is append-only'
        USING ERRCODE = '23514';
END;
$$;

CREATE FUNCTION iam_bump_project_membership_security_version()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    UPDATE iam_users
       SET security_version = security_version + 1
     WHERE id = NEW.user_id;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_project_membership_target
    BEFORE INSERT ON project_memberships
    FOR EACH ROW EXECUTE FUNCTION validate_project_membership_target();

CREATE TRIGGER trg_project_membership_guard
    BEFORE UPDATE ON project_memberships
    FOR EACH ROW EXECUTE FUNCTION guard_project_membership_update();

CREATE TRIGGER trg_project_membership_delete_guard
    BEFORE DELETE ON project_memberships
    FOR EACH ROW EXECUTE FUNCTION reject_project_membership_delete();

CREATE TRIGGER trg_project_membership_bump_security
    AFTER INSERT OR UPDATE ON project_memberships
    FOR EACH ROW EXECUTE FUNCTION iam_bump_project_membership_security_version();

-- Extend the closed IAM source expectation mapping for the new native events.
DO $project_membership_expectation_contract$
DECLARE
    current_definition TEXT;
    membership_definition TEXT := $membership_check$
        producer_id = 'iam-transactional-producer'
        AND source_system = 'iam'
        AND source_record_type = 'iam_security_audit_events'
        AND source_sequence = 0
        AND expected_event_type IN (
            'access.project.membership_granted',
            'access.project.membership_revoked'
        )
    $membership_check$;
BEGIN
    IF to_regclass('public.audit_source_expectations') IS NOT NULL THEN
        SELECT pg_get_expr(contract.conbin, contract.conrelid)
          INTO current_definition
          FROM pg_constraint contract
         WHERE contract.conrelid =
                   'public.audit_source_expectations'::regclass
           AND contract.conname = 'ck_audit_source_expectation_contract';

        IF current_definition IS NULL THEN
            RAISE EXCEPTION
                'Required Audit source expectation shape contract is missing';
        END IF;
        IF position(
                'access.project.membership_granted' IN current_definition
           ) = 0
           OR position(
                'access.project.membership_revoked' IN current_definition
           ) = 0 THEN
            EXECUTE format(
                'ALTER TABLE public.audit_source_expectations '
                || 'DROP CONSTRAINT ck_audit_source_expectation_contract, '
                || 'ADD CONSTRAINT ck_audit_source_expectation_contract '
                || 'CHECK ((%s) OR (%s)) NOT VALID',
                current_definition,
                membership_definition
            );
            ALTER TABLE audit_source_expectations
                VALIDATE CONSTRAINT ck_audit_source_expectation_contract;
        END IF;
    END IF;
END;
$project_membership_expectation_contract$;

CREATE OR REPLACE FUNCTION audit_expect_iam_security_event()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public
AS $$
DECLARE
    canonical_event_type VARCHAR(160);
BEGIN
    canonical_event_type := CASE NEW.event_type
        WHEN 'INITIAL_ADMIN_BOOTSTRAPPED' THEN 'access.bootstrap.completed'
        WHEN 'EMERGENCY_ADMIN_RECOVERED' THEN 'access.recovery.completed'
        WHEN 'USER_CREATED' THEN 'access.user.created'
        WHEN 'USER_PROFILE_UPDATED' THEN 'access.user.profile_updated'
        WHEN 'USER_ACCESS_REPLACED' THEN 'access.user.permissions_replaced'
        WHEN 'USER_TEMPORARY_PASSWORD_RESET' THEN 'access.user.temporary_password_reset'
        WHEN 'USER_PASSWORD_CHANGED' THEN 'access.user.password_changed'
        WHEN 'USER_SESSIONS_REVOKED' THEN 'access.user.sessions_revoked'
        WHEN 'ROLE_PERMISSIONS_REPLACED' THEN 'access.role.permissions_replaced'
        WHEN 'PROJECT_MEMBERSHIP_GRANTED' THEN 'access.project.membership_granted'
        WHEN 'PROJECT_MEMBERSHIP_REVOKED' THEN 'access.project.membership_revoked'
        ELSE NULL
    END;

    IF canonical_event_type IS NOT NULL THEN
        PERFORM public.audit_register_source_expectation(
            'iam-transactional-producer', canonical_event_type, NEW.occurred_at,
            'iam', 'iam_security_audit_events', NEW.id::TEXT, 0
        );
    END IF;

    IF NEW.event_type = 'USER_PROFILE_UPDATED'
       AND (NEW.metadata #>> '{before,status}')
           IS DISTINCT FROM (NEW.metadata #>> '{after,status}')
    THEN
        PERFORM public.audit_register_source_expectation(
            'iam-transactional-producer', 'access.user.status_changed', NEW.occurred_at,
            'iam', 'iam_security_audit_events', NEW.id::TEXT, 1
        );
    END IF;
    RETURN NEW;
END;
$$;

REVOKE ALL ON TABLE project_memberships FROM PUBLIC;

DO $project_membership_runtime_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        REVOKE ALL ON TABLE project_memberships FROM qa_runtime;
        GRANT SELECT, INSERT ON TABLE project_memberships TO qa_runtime;
        GRANT UPDATE (
            revoked_at, revoked_by, revocation_reason, revision
        ) ON TABLE project_memberships TO qa_runtime;
        REVOKE EXECUTE ON FUNCTION validate_project_membership_target()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION guard_project_membership_update()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION reject_project_membership_delete()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION iam_bump_project_membership_security_version()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION audit_expect_iam_security_event()
            FROM qa_runtime;
        IF to_regprocedure(
                'public.audit_register_source_expectation('
                || 'character varying,character varying,'
                || 'timestamp with time zone,character varying,'
                || 'character varying,character varying,bigint)'
           ) IS NOT NULL THEN
            REVOKE EXECUTE ON FUNCTION audit_register_source_expectation(
                VARCHAR, VARCHAR, TIMESTAMPTZ, VARCHAR,
                VARCHAR, VARCHAR, BIGINT
            ) FROM qa_runtime;
        END IF;
    END IF;
END
$project_membership_runtime_acl$;

REVOKE ALL ON FUNCTION validate_project_membership_target() FROM PUBLIC;
REVOKE ALL ON FUNCTION guard_project_membership_update() FROM PUBLIC;
REVOKE ALL ON FUNCTION reject_project_membership_delete() FROM PUBLIC;
REVOKE ALL ON FUNCTION iam_bump_project_membership_security_version() FROM PUBLIC;
REVOKE ALL ON FUNCTION audit_expect_iam_security_event() FROM PUBLIC;
DO $project_membership_audit_function_acl$
BEGIN
    IF to_regprocedure(
            'public.audit_register_source_expectation('
            || 'character varying,character varying,'
            || 'timestamp with time zone,character varying,'
            || 'character varying,character varying,bigint)'
       ) IS NOT NULL THEN
        REVOKE ALL ON FUNCTION audit_register_source_expectation(
            VARCHAR, VARCHAR, TIMESTAMPTZ, VARCHAR,
            VARCHAR, VARCHAR, BIGINT
        ) FROM PUBLIC;
    END IF;
END
$project_membership_audit_function_acl$;

COMMENT ON TABLE project_memberships IS
    'Append-only grant/revoke history for durable local-IAM project scope.';
COMMENT ON COLUMN project_memberships.revision IS
    '1 for the immutable active grant and 2 after the single fenced revoke.';
