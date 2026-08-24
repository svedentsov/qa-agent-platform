-- Global evaluator versions remain immutable, while their catalog-facing
-- label and description are administrator-editable definition metadata.
-- Preserve the revision, routing and lifecycle guards introduced in V587
-- and the bounded empty-draft deletion from V725.

CREATE OR REPLACE FUNCTION guard_push_evaluator_template_definition_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $guard_push_evaluator_template_definition_mutation$
DECLARE
    metadata_changed boolean;
    routing_changed boolean;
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

    metadata_changed := NEW.label IS DISTINCT FROM OLD.label
        OR NEW.description IS DISTINCT FROM OLD.description;
    routing_changed := NEW.current_version_id
            IS DISTINCT FROM OLD.current_version_id
        OR NEW.production_version_id
            IS DISTINCT FROM OLD.production_version_id
        OR NEW.lifecycle_state IS DISTINCT FROM OLD.lifecycle_state;

    IF NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
        OR NEW.family_code IS DISTINCT FROM OLD.family_code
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
        OR metadata_changed = routing_changed
    THEN
        RAISE EXCEPTION 'push evaluator template definition mutation is invalid'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$guard_push_evaluator_template_definition_mutation$;

COMMENT ON FUNCTION guard_push_evaluator_template_definition_mutation() IS
    'Guards evaluator definitions; permits revisioned metadata-only edits and bounded lifecycle or version-label moves.';
