-- Evaluator identity is now fully described by its project-scoped code and
-- immutable family. The former implementation key encoded a retired
-- template/clone model and is not part of the configurable evaluator contract.

CREATE OR REPLACE FUNCTION guard_push_evaluator_definition_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $guard_push_evaluator_definition_mutation$
BEGIN
    IF TG_OP = 'DELETE' THEN
        IF OLD.ownership_kind <> 'PROJECT'
            OR OLD.lifecycle_state <> 'DRAFT'
            OR OLD.ever_bound
            OR OLD.ever_executed
            OR EXISTS (
                SELECT 1
                  FROM push_evaluator_prompt_definitions prompt_definition
                 WHERE prompt_definition.project_id = OLD.project_id
                   AND prompt_definition.evaluator_code = OLD.evaluator_code
            )
        THEN
            RAISE EXCEPTION 'push evaluator definition requires archive'
                USING ERRCODE = '23514';
        END IF;
        RETURN OLD;
    END IF;

    IF NEW.project_id IS DISTINCT FROM OLD.project_id
        OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
        OR NEW.ownership_kind IS DISTINCT FROM OLD.ownership_kind
        OR NEW.family_code IS DISTINCT FROM OLD.family_code
        OR NEW.created_by IS DISTINCT FROM OLD.created_by
        OR NEW.created_at IS DISTINCT FROM OLD.created_at
        OR (OLD.ever_bound AND NOT NEW.ever_bound)
        OR (OLD.ever_executed AND NOT NEW.ever_executed)
        OR NEW.definition_revision <> OLD.definition_revision + 1
        OR NEW.updated_at < OLD.updated_at
    THEN
        RAISE EXCEPTION 'push evaluator definition mutation is invalid'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$guard_push_evaluator_definition_mutation$;

ALTER TABLE push_evaluator_definitions
    DROP CONSTRAINT chk_push_evaluator_definition_ownership,
    DROP COLUMN implementation_key;

COMMENT ON TABLE push_evaluator_definitions IS
    'Project-scoped configurable evaluator catalog; evaluator_code is the sole executable identity.';
