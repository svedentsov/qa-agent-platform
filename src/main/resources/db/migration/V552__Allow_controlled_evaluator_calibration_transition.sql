-- Prompt versions remain append-only. The only mutable bit is the terminal
-- quality state written by the exact held-out calibration activation path.
CREATE OR REPLACE FUNCTION guard_push_evaluator_prompt_version_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE'
        OR NEW.id IS DISTINCT FROM OLD.id
        OR NEW.project_id IS DISTINCT FROM OLD.project_id
        OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
        OR NEW.version_number IS DISTINCT FROM OLD.version_number
        OR NEW.base_version_id IS DISTINCT FROM OLD.base_version_id
        OR NEW.prompt_artifact_id IS DISTINCT FROM OLD.prompt_artifact_id
        OR NEW.prompt_digest IS DISTINCT FROM OLD.prompt_digest
        OR NEW.safety_envelope_version IS DISTINCT FROM OLD.safety_envelope_version
        OR NEW.rubric_version IS DISTINCT FROM OLD.rubric_version
        OR NEW.rubric_digest IS DISTINCT FROM OLD.rubric_digest
        OR NEW.output_schema_version IS DISTINCT FROM OLD.output_schema_version
        OR NEW.output_schema_digest IS DISTINCT FROM OLD.output_schema_digest
        OR NEW.model_binding_mode IS DISTINCT FROM OLD.model_binding_mode
        OR NEW.model_ref IS DISTINCT FROM OLD.model_ref
        OR NEW.model_binding_version IS DISTINCT FROM OLD.model_binding_version
        OR NEW.protection_json IS DISTINCT FROM OLD.protection_json
        OR NEW.lint_issues_json IS DISTINCT FROM OLD.lint_issues_json
        OR NEW.idempotency_key_hash IS DISTINCT FROM OLD.idempotency_key_hash
        OR NEW.request_fingerprint IS DISTINCT FROM OLD.request_fingerprint
        OR NEW.created_by IS DISTINCT FROM OLD.created_by
        OR NEW.created_at IS DISTINCT FROM OLD.created_at
        OR OLD.quality_state = 'CALIBRATED'
        OR NEW.quality_state <> 'CALIBRATED'
    THEN
        RAISE EXCEPTION 'push evaluator prompt version mutation is invalid'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;

DROP TRIGGER IF EXISTS trg_push_evaluator_prompt_versions_append_only
    ON push_evaluator_prompt_versions;

CREATE TRIGGER trg_push_evaluator_prompt_versions_guarded
    BEFORE UPDATE OR DELETE ON push_evaluator_prompt_versions
    FOR EACH ROW
    EXECUTE FUNCTION guard_push_evaluator_prompt_version_mutation();
