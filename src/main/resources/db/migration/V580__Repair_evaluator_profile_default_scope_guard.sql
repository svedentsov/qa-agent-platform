-- V577 renamed the evaluator-profile tables but PostgreSQL function bodies
-- keep relation names as text. Replace the last V4-era default-selection
-- guard so a clean V1 publication can be selected as the project default.

SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

ALTER TRIGGER trg_push_evaluator_profile_v4_default_events_append_only
    ON push_evaluator_profile_default_events
    RENAME TO trg_push_evaluator_profile_default_events_append_only;

ALTER TRIGGER trg_push_evaluator_profile_v4_default_events_project_scope
    ON push_evaluator_profile_default_events
    RENAME TO trg_push_evaluator_profile_default_events_project_scope;

ALTER TRIGGER trg_push_evaluator_profile_v4_publications_append_only
    ON push_evaluator_profile_publications
    RENAME TO trg_push_evaluator_profile_publications_append_only;

ALTER FUNCTION guard_push_evaluator_profile_v4_default_event()
    RENAME TO guard_push_evaluator_profile_default_event;

CREATE OR REPLACE FUNCTION guard_push_evaluator_profile_default_event()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM push_evaluator_profile_publications publication
         WHERE publication.id = NEW.publication_id
           AND publication.project_id = NEW.project_id
    ) THEN
        RAISE EXCEPTION
            'evaluator profile default publication does not belong to project'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;

DO $assert_evaluator_profile_default_guard_is_v1$
DECLARE
    legacy_functions BIGINT;
    legacy_triggers BIGINT;
BEGIN
    SELECT count(*)
      INTO legacy_functions
      FROM pg_proc procedure
      JOIN pg_namespace namespace
        ON namespace.oid = procedure.pronamespace
     WHERE namespace.nspname = 'public'
       AND procedure.proname LIKE 'guard_push_evaluator_profile_v4%';

    SELECT count(*)
      INTO legacy_triggers
      FROM pg_trigger trigger_definition
     WHERE NOT trigger_definition.tgisinternal
       AND trigger_definition.tgname LIKE 'trg_push_evaluator_profile_v4%';

    IF legacy_functions <> 0 OR legacy_triggers <> 0 THEN
        RAISE EXCEPTION
            'V1 evaluator profile default guard still contains V4 object names';
    END IF;
END
$assert_evaluator_profile_default_guard_is_v1$;

COMMENT ON FUNCTION guard_push_evaluator_profile_default_event() IS
    'Rejects a V1 default selection when its immutable publication belongs to another project.';
