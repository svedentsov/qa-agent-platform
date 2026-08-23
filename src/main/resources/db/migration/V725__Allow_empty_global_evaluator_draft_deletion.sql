-- Global evaluator definitions are immutable once they own a version.  An
-- administrator may, however, remove an accidentally created empty draft.
-- Keep every other mutation guard from V587 unchanged.

CREATE OR REPLACE FUNCTION guard_push_evaluator_template_definition_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $guard_push_evaluator_template_definition_mutation$
BEGIN
    IF TG_OP = 'DELETE' THEN
        IF OLD.lifecycle_state <> 'DRAFT'
            OR OLD.current_version_id IS NOT NULL
            OR OLD.production_version_id IS NOT NULL
            OR EXISTS (
                SELECT 1
                  FROM push_evaluator_template_versions version
                 WHERE version.evaluator_code = OLD.evaluator_code
            )
        THEN
            RAISE EXCEPTION
                'only an empty global evaluator draft can be deleted'
                USING ERRCODE = '23514';
        END IF;
        RETURN OLD;
    END IF;

    IF NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
        OR NEW.family_code IS DISTINCT FROM OLD.family_code
        OR NEW.label IS DISTINCT FROM OLD.label
        OR NEW.description IS DISTINCT FROM OLD.description
        OR (
            NEW.lifecycle_state IS DISTINCT FROM OLD.lifecycle_state
            AND NOT (
                OLD.lifecycle_state = 'DRAFT'
                AND NEW.lifecycle_state = 'ACTIVE'
            )
        )
        OR NEW.idempotency_key_hash IS DISTINCT FROM OLD.idempotency_key_hash
        OR NEW.request_fingerprint IS DISTINCT FROM OLD.request_fingerprint
        OR NEW.created_by IS DISTINCT FROM OLD.created_by
        OR NEW.created_at IS DISTINCT FROM OLD.created_at
        OR NEW.definition_revision <> OLD.definition_revision + 1
        OR NEW.updated_at < OLD.updated_at
        OR (
            NEW.current_version_id IS NOT DISTINCT FROM OLD.current_version_id
            AND NEW.production_version_id
                IS NOT DISTINCT FROM OLD.production_version_id
            AND NEW.lifecycle_state IS NOT DISTINCT FROM OLD.lifecycle_state
        )
    THEN
        RAISE EXCEPTION 'push evaluator template definition mutation is invalid'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$guard_push_evaluator_template_definition_mutation$;

COMMENT ON FUNCTION guard_push_evaluator_template_definition_mutation() IS
    'Guards global evaluator definitions; only empty DRAFT definitions may be deleted.';

DO $allow_empty_global_evaluator_draft_runtime_delete$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT DELETE ON TABLE push_evaluator_template_definitions
            TO qa_runtime;
    END IF;
END
$allow_empty_global_evaluator_draft_runtime_delete$;
