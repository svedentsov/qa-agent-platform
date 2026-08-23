-- V657 published context-free successors. The old immutable versions cannot
-- be decoded by the new enum and are intentionally unsupported after the hard
-- cutover, so retain only the active current/production version of each check.

DO $purge_legacy_evaluator_versions_v659$
DECLARE
    removed_definition_count integer;
    removed_version_count integer;
BEGIN
    ALTER TABLE push_evaluator_template_definitions DISABLE TRIGGER USER;
    ALTER TABLE push_evaluator_template_versions DISABLE TRIGGER USER;

    -- The retained V657 successors no longer need to point at a version that
    -- will be removed. Their content and prompt digests remain unchanged.
    UPDATE push_evaluator_template_versions version
       SET base_version_id = NULL
     WHERE EXISTS (
               SELECT 1
                 FROM push_evaluator_template_definitions definition
                WHERE definition.lifecycle_state = 'ACTIVE'
                  AND definition.current_version_id = version.id
                  AND definition.production_version_id = version.id
           )
       AND version.base_version_id IS NOT NULL;

    -- Archived checks are not part of the current validation catalog and may
    -- still have a legacy context-bound current version.
    UPDATE push_evaluator_template_definitions
       SET current_version_id = NULL,
           production_version_id = NULL
     WHERE lifecycle_state <> 'ACTIVE';

    DELETE FROM push_evaluator_template_versions version
     WHERE NOT EXISTS (
               SELECT 1
                 FROM push_evaluator_template_definitions definition
                WHERE definition.lifecycle_state = 'ACTIVE'
                  AND definition.current_version_id = version.id
                  AND definition.production_version_id = version.id
           );
    GET DIAGNOSTICS removed_version_count = ROW_COUNT;

    DELETE FROM push_evaluator_template_definitions definition
     WHERE definition.lifecycle_state <> 'ACTIVE';
    GET DIAGNOSTICS removed_definition_count = ROW_COUNT;

    ALTER TABLE push_evaluator_template_versions ENABLE TRIGGER USER;
    ALTER TABLE push_evaluator_template_definitions ENABLE TRIGGER USER;

    IF EXISTS (
        SELECT 1
          FROM push_evaluator_template_definitions definition
         WHERE definition.lifecycle_state <> 'ACTIVE'
            OR definition.current_version_id IS NULL
            OR definition.production_version_id IS NULL
            OR definition.current_version_id <> definition.production_version_id
    ) OR EXISTS (
        SELECT 1
          FROM push_evaluator_template_versions version
         WHERE EXISTS (
                   SELECT 1
                     FROM jsonb_array_elements(
                         COALESCE(
                             version.runtime_configuration_json->'inputs',
                             '[]'::jsonb
                         )
                     ) input
                    WHERE input->>'source' IN ('LOCALE', 'CAMPAIGN_TYPE')
               )
    ) OR (
        SELECT count(*) FROM push_evaluator_template_versions
    ) <> (
        SELECT count(*) FROM push_evaluator_template_definitions
    ) THEN
        RAISE EXCEPTION 'Legacy evaluator version survived V659 hard cutover'
            USING ERRCODE = '23514';
    END IF;

    RAISE NOTICE
        'V659 removed % archived definitions and % historical evaluator versions',
        removed_definition_count,
        removed_version_count;
END
$purge_legacy_evaluator_versions_v659$;
