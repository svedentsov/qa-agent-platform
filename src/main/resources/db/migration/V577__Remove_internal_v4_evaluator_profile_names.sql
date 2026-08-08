-- The public API has always converged on /api/v1. Remove the remaining
-- generation number from the live evaluator-profile schema and normalize
-- retained run markers. Historical Flyway files remain unchanged.

SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

ALTER TABLE push_evaluation_runs
    DROP CONSTRAINT chk_push_evaluation_runs_audit_api_version;

UPDATE push_evaluation_runs
   SET audit_api_version = 'V1'
 WHERE audit_api_version IN ('V3', 'V4');

ALTER TABLE push_evaluation_runs
    ADD CONSTRAINT chk_push_evaluation_runs_audit_api_version
        CHECK (audit_api_version = 'V1');

ALTER TABLE push_evaluator_profile_v4_publications
    RENAME TO push_evaluator_profile_publications;
ALTER TABLE push_evaluator_profile_v4_runtime_materializations
    RENAME TO push_evaluator_profile_runtime_materializations;
ALTER TABLE push_evaluator_profile_v4_default_events
    RENAME TO push_evaluator_profile_default_events;

UPDATE push_evaluator_profile_publications
   SET publication_version = 'push-evaluator-profile-v1-publication-v1'
 WHERE publication_version = 'push-evaluator-profile-v4-publication-v1';

ALTER TABLE push_evaluator_profile_publications
    DROP CONSTRAINT chk_push_evaluator_profile_v4_publication_shape;
ALTER TABLE push_evaluator_profile_publications
    ADD CONSTRAINT chk_push_evaluator_profile_publication_shape
        CHECK (
            publication_version = 'push-evaluator-profile-v1-publication-v1'
            AND profile_version > 0
            AND jsonb_typeof(evaluator_bindings_json) = 'array'
            AND jsonb_array_length(evaluator_bindings_json) > 0
            AND execution_plan_digest ~ '^[0-9a-f]{64}$'
            AND btrim(published_by) <> ''
        );

-- Rename the run-snapshot key. Test information is intentionally not copied;
-- only immutable operational lineage is retained.
UPDATE push_evaluation_runs
   SET input_snapshot_json = (
       jsonb_set(
           input_snapshot_json,
           '{profileRuntime,evaluatorPublication}',
           input_snapshot_json #> '{profileRuntime,evaluatorV4Publication}',
           TRUE
       ) #- '{profileRuntime,evaluatorV4Publication}'
   )
 WHERE input_snapshot_json #> '{profileRuntime,evaluatorV4Publication}'
       IS NOT NULL;

DO $rename_evaluator_profile_constraints$
DECLARE
    constraint_row RECORD;
    renamed TEXT;
BEGIN
    FOR constraint_row IN
        SELECT conrelid::REGCLASS AS table_name, conname
          FROM pg_constraint
         WHERE conrelid IN (
             'push_evaluator_profile_publications'::REGCLASS,
             'push_evaluator_profile_runtime_materializations'::REGCLASS,
             'push_evaluator_profile_default_events'::REGCLASS
         )
           AND conname LIKE '%\_v4\_%' ESCAPE '\'
         ORDER BY conname
    LOOP
        renamed := replace(constraint_row.conname, '_v4_', '_');
        EXECUTE format(
            'ALTER TABLE %s RENAME CONSTRAINT %I TO %I',
            constraint_row.table_name,
            constraint_row.conname,
            renamed
        );
    END LOOP;
END
$rename_evaluator_profile_constraints$;

DO $rename_evaluator_profile_indexes$
DECLARE
    index_row RECORD;
    renamed TEXT;
BEGIN
    FOR index_row IN
        SELECT schemaname, indexname
          FROM pg_indexes
         WHERE schemaname = 'public'
           AND indexname LIKE '%\_v4\_%' ESCAPE '\'
         ORDER BY indexname
    LOOP
        renamed := replace(index_row.indexname, '_v4_', '_');
        IF to_regclass(format('%I.%I', index_row.schemaname, renamed))
                IS NULL THEN
            EXECUTE format(
                'ALTER INDEX %I.%I RENAME TO %I',
                index_row.schemaname,
                index_row.indexname,
                renamed
            );
        END IF;
    END LOOP;
END
$rename_evaluator_profile_indexes$;

DO $assert_internal_v4_names_removed$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM pg_class relation
          JOIN pg_namespace namespace
            ON namespace.oid = relation.relnamespace
         WHERE namespace.nspname = 'public'
           AND lower(relation.relname) LIKE '%v4%'
    ) OR EXISTS (
        SELECT 1
          FROM pg_constraint
         WHERE lower(conname) LIKE '%v4%'
    ) OR EXISTS (
        SELECT 1
          FROM push_evaluation_runs
         WHERE audit_api_version <> 'V1'
    ) THEN
        RAISE EXCEPTION 'internal v4 evaluator-profile names remain after v577';
    END IF;
END
$assert_internal_v4_names_removed$;
