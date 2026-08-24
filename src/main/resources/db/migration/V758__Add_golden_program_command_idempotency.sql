-- Race-safe identity for Golden DRAFT creation and fail-closed participant
-- role eligibility. Raw idempotency keys are never persisted.

ALTER TABLE push_quality_golden_programs
    ADD COLUMN idempotency_key_hash CHAR(64),
    ADD COLUMN request_fingerprint CHAR(64);

UPDATE push_quality_golden_programs
   SET idempotency_key_hash = encode(digest(convert_to(
           'legacy-golden-program:' || id::TEXT, 'UTF8'
       ), 'sha256'), 'hex'),
       request_fingerprint = encode(digest(convert_to(
           'golden-draft-v1:' || project_id::TEXT || ':'
           || profile_publication_id::TEXT, 'UTF8'
       ), 'sha256'), 'hex')
 WHERE idempotency_key_hash IS NULL OR request_fingerprint IS NULL;

ALTER TABLE push_quality_golden_programs
    ALTER COLUMN idempotency_key_hash SET NOT NULL,
    ALTER COLUMN request_fingerprint SET NOT NULL,
    ADD CONSTRAINT ck_push_quality_golden_program_command_hashes CHECK (
        idempotency_key_hash ~ '^[0-9a-f]{64}$'
        AND request_fingerprint ~ '^[0-9a-f]{64}$'
    );

CREATE UNIQUE INDEX uq_push_quality_golden_program_command_identity
    ON push_quality_golden_programs(
        project_id, created_by, idempotency_key_hash
    );

CREATE FUNCTION guard_push_quality_golden_command_identity_v758()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.idempotency_key_hash IS DISTINCT FROM OLD.idempotency_key_hash
       OR NEW.request_fingerprint IS DISTINCT FROM OLD.request_fingerprint THEN
        RAISE EXCEPTION 'Golden DRAFT command identity is immutable'
            USING ERRCODE = '40001';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_command_identity_v758
    BEFORE UPDATE ON push_quality_golden_programs
    FOR EACH ROW EXECUTE FUNCTION guard_push_quality_golden_command_identity_v758();

CREATE FUNCTION push_quality_golden_role_allowed_v758(
    target_user_id UUID,
    target_role VARCHAR
)
RETURNS BOOLEAN
LANGUAGE plpgsql
STABLE
AS $$
DECLARE
    required_permission_code VARCHAR;
BEGIN
    required_permission_code := CASE target_role
            WHEN 'REVIEWER_A' THEN 'PUSH_QUALITY_ANNOTATE'
            WHEN 'REVIEWER_B' THEN 'PUSH_QUALITY_ANNOTATE'
            WHEN 'ADJUDICATOR' THEN 'PUSH_QUALITY_ADJUDICATE'
            WHEN 'QA_LEAD' THEN 'PUSH_QUALITY_EVALUATOR_APPROVE'
            ELSE NULL
        END;
    IF required_permission_code IS NULL THEN
        RETURN FALSE;
    END IF;
    RETURN EXISTS (
        SELECT 1
          FROM iam_users actor
         WHERE actor.id = target_user_id
           AND actor.account_type = 'HUMAN'
           AND actor.identity_source = 'LOCAL'
           AND actor.status = 'ACTIVE'
           AND actor.interactive_login_allowed
           AND (
               EXISTS (
                   SELECT 1
                     FROM iam_user_permissions user_permission
                     JOIN iam_permissions permission
                       ON permission.id = user_permission.permission_id
                      AND permission.enabled
                    WHERE user_permission.user_id = actor.id
                      AND permission.code = required_permission_code
               )
               OR EXISTS (
                   SELECT 1
                     FROM iam_user_roles user_role
                     JOIN iam_roles role
                       ON role.id = user_role.role_id
                      AND NOT role.is_archived
                     JOIN iam_role_permissions role_permission
                       ON role_permission.role_id = role.id
                     JOIN iam_permissions permission
                       ON permission.id = role_permission.permission_id
                      AND permission.enabled
                    WHERE user_role.user_id = actor.id
                      AND permission.code = required_permission_code
               )
               OR EXISTS (
                   SELECT 1
                     FROM iam_user_roles user_role
                     JOIN iam_roles role
                       ON role.id = user_role.role_id
                      AND NOT role.is_archived
                    WHERE user_role.user_id = actor.id
                      AND role.code = 'ADMIN'
               )
           )
    );
END;
$$;

CREATE FUNCTION validate_push_quality_golden_participant_permission_v758()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NOT push_quality_golden_role_allowed_v758(
        NEW.participant_user_id, NEW.participant_role
    ) THEN
        RAISE EXCEPTION 'Golden participant lacks role-specific permission'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_participant_permission_v758
    BEFORE INSERT ON push_quality_golden_program_participants
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_participant_permission_v758();

CREATE FUNCTION validate_push_quality_golden_registry_permissions_v758()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.status = 'DRAFT' AND NEW.status = 'REGISTRY_FROZEN'
       AND EXISTS (
           SELECT 1
             FROM push_quality_golden_program_participants participant
            WHERE participant.program_id = NEW.id
              AND participant.project_id = NEW.project_id
              AND participant.revoked_at IS NULL
              AND NOT push_quality_golden_role_allowed_v758(
                  participant.participant_user_id,
                  participant.participant_role
              )
       ) THEN
        RAISE EXCEPTION 'Golden registry contains a participant without current role permission'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_registry_permissions_v758
    BEFORE UPDATE ON push_quality_golden_programs
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_registry_permissions_v758();

REVOKE ALL ON FUNCTION guard_push_quality_golden_command_identity_v758()
    FROM PUBLIC;
REVOKE ALL ON FUNCTION push_quality_golden_role_allowed_v758(UUID, VARCHAR)
    FROM PUBLIC;
REVOKE ALL ON FUNCTION validate_push_quality_golden_participant_permission_v758()
    FROM PUBLIC;
REVOKE ALL ON FUNCTION validate_push_quality_golden_registry_permissions_v758()
    FROM PUBLIC;

DO $golden_command_v758_runtime_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT INSERT (
            idempotency_key_hash, request_fingerprint
        ) ON TABLE push_quality_golden_programs TO qa_runtime;
        REVOKE EXECUTE ON FUNCTION
            guard_push_quality_golden_command_identity_v758()
            FROM qa_runtime;
        GRANT EXECUTE ON FUNCTION
            push_quality_golden_role_allowed_v758(UUID, VARCHAR)
            TO qa_runtime;
        REVOKE EXECUTE ON FUNCTION
            validate_push_quality_golden_participant_permission_v758()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION
            validate_push_quality_golden_registry_permissions_v758()
            FROM qa_runtime;
    END IF;
END;
$golden_command_v758_runtime_acl$;

COMMENT ON COLUMN push_quality_golden_programs.idempotency_key_hash IS
    'SHA-256 of the bounded caller key; the raw idempotency key is never stored.';
COMMENT ON COLUMN push_quality_golden_programs.request_fingerprint IS
    'SHA-256 of the immutable Golden DRAFT request identity.';
