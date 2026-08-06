-- The application checks lifecycle before compiling a profile snapshot.  This
-- insert-time guard closes the archive-versus-publish race at the durable
-- boundary: existing immutable snapshots stay readable, while a snapshot
-- cannot be created after its evaluator has been archived.

CREATE OR REPLACE FUNCTION guard_push_profile_v3_evaluator_lifecycle()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    bound_definition RECORD;
BEGIN
    IF NEW.snapshot_version NOT IN (
        'push-profile-v3-publication-snapshot-v3',
        'push-profile-v3-publication-snapshot-v4'
    ) THEN
        RETURN NEW;
    END IF;

    -- A SHARE lock conflicts with lifecycle UPDATE.  Therefore an archive
    -- committed first is observed as ARCHIVED and rejected; otherwise the
    -- snapshot commits first and remains an allowed historical binding.
    FOR bound_definition IN
        SELECT definition.evaluator_code, definition.lifecycle_state
          FROM jsonb_array_elements(
                   NEW.publication_snapshot_json -> 'resolvedEvaluators'
               ) evaluator
          JOIN push_evaluator_definitions definition
            ON definition.project_id = NEW.project_id
           AND definition.evaluator_code = evaluator ->> 'evaluatorCode'
         FOR SHARE OF definition
    LOOP
        IF bound_definition.lifecycle_state = 'ARCHIVED' THEN
            RAISE EXCEPTION
                'archived Push evaluator cannot be newly bound: %',
                bound_definition.evaluator_code
                USING ERRCODE = '23514';
        END IF;
    END LOOP;
    RETURN NEW;
END
$$;

CREATE TRIGGER trg_push_profile_v3_evaluator_lifecycle
    BEFORE INSERT ON push_profile_v3_publication_snapshots
    FOR EACH ROW
    EXECUTE FUNCTION guard_push_profile_v3_evaluator_lifecycle();

COMMENT ON FUNCTION guard_push_profile_v3_evaluator_lifecycle() IS
    'Rejects a new v3/v4 profile publication snapshot if it binds an archived project evaluator; immutable historical snapshots remain readable.';
