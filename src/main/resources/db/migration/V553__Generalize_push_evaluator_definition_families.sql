-- Generalize evaluator definition identity without rewriting historical
-- lifecycle events. Existing ToV overlays retain their precise family.

ALTER TABLE push_evaluator_definitions
    ADD COLUMN family_code VARCHAR(80) NOT NULL DEFAULT 'UNCLASSIFIED';

-- The lifecycle guard predates family_code.  Keep definitions immutable, but
-- allow this one server-owned backfill transition and make it a revision.
CREATE OR REPLACE FUNCTION guard_push_evaluator_definition_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        IF OLD.ownership_kind <> 'PROJECT'
            OR OLD.lifecycle_state <> 'DRAFT'
            OR OLD.ever_bound
            OR OLD.ever_executed
            OR OLD.ever_calibrated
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
        OR NEW.implementation_key IS DISTINCT FROM OLD.implementation_key
        OR NEW.ownership_kind IS DISTINCT FROM OLD.ownership_kind
        OR NEW.created_by IS DISTINCT FROM OLD.created_by
        OR NEW.created_at IS DISTINCT FROM OLD.created_at
        OR (OLD.ever_bound AND NOT NEW.ever_bound)
        OR (OLD.ever_executed AND NOT NEW.ever_executed)
        OR (OLD.ever_calibrated AND NOT NEW.ever_calibrated)
        OR (
            NEW.family_code IS DISTINCT FROM OLD.family_code
            AND NOT (
                OLD.family_code = 'UNCLASSIFIED'
                AND NEW.family_code = 'TONE_OF_VOICE'
            )
        )
        OR NEW.definition_revision <> OLD.definition_revision + 1
        OR NEW.updated_at < OLD.updated_at
    THEN
        RAISE EXCEPTION 'push evaluator definition mutation is invalid'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;

UPDATE push_evaluator_definitions
   SET family_code = 'TONE_OF_VOICE',
       definition_revision = definition_revision + 1,
       updated_at = GREATEST(updated_at, NOW())
 WHERE evaluator_code LIKE 'TOV\_%' ESCAPE '\';

ALTER TABLE push_evaluator_definitions
    ALTER COLUMN family_code DROP DEFAULT,
    DROP CONSTRAINT chk_push_evaluator_definition_codes,
    ADD CONSTRAINT chk_push_evaluator_definition_codes
        CHECK (
            evaluator_code ~ '^[A-Z][A-Z0-9_]{1,119}$'
            AND implementation_key ~ '^[A-Z][A-Z0-9_]{1,119}$'
        ),
    ADD CONSTRAINT chk_push_evaluator_definition_family
        CHECK (family_code ~ '^[A-Z][A-Z0-9_]{1,79}$');

ALTER TABLE push_evaluator_definition_events
    DROP CONSTRAINT chk_push_evaluator_definition_event_shape,
    ADD CONSTRAINT chk_push_evaluator_definition_event_shape
        CHECK (
            evaluator_code ~ '^[A-Z][A-Z0-9_]{1,119}$'
            AND definition_revision > 0
            AND (before_json IS NULL OR jsonb_typeof(before_json) = 'object')
            AND (after_json IS NULL OR jsonb_typeof(after_json) = 'object')
            AND btrim(actor_id) <> ''
            AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
            AND request_fingerprint ~ '^[0-9a-f]{64}$'
        );

CREATE INDEX idx_push_evaluator_definitions_family_catalog
    ON push_evaluator_definitions(
        project_id, family_code, lifecycle_state, updated_at DESC, evaluator_code
    );

COMMENT ON COLUMN push_evaluator_definitions.family_code IS
    'Stable server-owned evaluator family; v1 ToV rows are backfilled to TONE_OF_VOICE.';
