-- Langfuse-aligned prompt lifecycle for Push evaluator versions.
-- LATEST remains the existing current_version_id pointer. PRODUCTION is an
-- independently movable pointer. Published profiles still pin exact IDs.

ALTER TABLE push_evaluator_prompt_definitions
    ADD COLUMN production_version_id UUID;

ALTER TABLE push_evaluator_prompt_versions
    ADD COLUMN model_configuration_json JSONB NOT NULL
        DEFAULT '{"temperature":0,"maxOutputTokens":1000}'::jsonb;

ALTER TABLE push_evaluator_prompt_versions
    ADD CONSTRAINT chk_push_evaluator_prompt_model_configuration
        CHECK (
            jsonb_typeof(model_configuration_json) = 'object'
            AND model_configuration_json ? 'temperature'
            AND model_configuration_json ? 'maxOutputTokens'
            AND (model_configuration_json ->> 'temperature')::numeric
                BETWEEN 0 AND 2
            AND (model_configuration_json ->> 'maxOutputTokens')::integer
                BETWEEN 64 AND 16384
        );

-- Replace the old current-version-only guard before backfilling the new
-- independently movable pointer in this same atomic migration.
CREATE OR REPLACE FUNCTION guard_push_evaluator_prompt_definition_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE'
        OR NEW.project_id IS DISTINCT FROM OLD.project_id
        OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
        OR NEW.family_code IS DISTINCT FROM OLD.family_code
        OR NEW.task_type IS DISTINCT FROM OLD.task_type
        OR NEW.created_by IS DISTINCT FROM OLD.created_by
        OR NEW.created_at IS DISTINCT FROM OLD.created_at
        OR NEW.definition_revision <> OLD.definition_revision + 1
        OR NEW.updated_at < OLD.updated_at
        OR (
            NEW.current_version_id IS NOT DISTINCT FROM OLD.current_version_id
            AND NEW.production_version_id IS NOT DISTINCT FROM
                OLD.production_version_id
        )
    THEN
        RAISE EXCEPTION 'push evaluator prompt definition mutation is invalid'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;

UPDATE push_evaluator_prompt_definitions
   SET production_version_id = current_version_id,
       definition_revision = definition_revision + 1,
       updated_at = GREATEST(updated_at, clock_timestamp())
 WHERE current_version_id IS NOT NULL;

DO $push_evaluator_prompt_runtime_acl$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        RETURN;
    END IF;

    GRANT SELECT, INSERT, UPDATE ON TABLE
        push_evaluator_prompt_definitions
    TO qa_runtime;

    GRANT SELECT, INSERT ON TABLE
        push_evaluator_prompt_versions
    TO qa_runtime;
END
$push_evaluator_prompt_runtime_acl$;

COMMENT ON COLUMN push_evaluator_prompt_definitions.production_version_id IS
    'Movable PRODUCTION label; may reference the deterministic packaged v1 ID.';
COMMENT ON COLUMN push_evaluator_prompt_versions.model_configuration_json IS
    'Immutable safe model parameters stored with the exact prompt version.';
