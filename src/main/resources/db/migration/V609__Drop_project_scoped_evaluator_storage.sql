-- PCQG-E12 hard cutover: the only executable evaluator identity is the
-- global definition plus its immutable global version chain. V608 records
-- and removes every project-owned row before this schema retirement.

DO $$
DECLARE
    residual_rows BIGINT;
    invalid_publications BIGINT;
BEGIN
    SELECT
          (SELECT count(*) FROM push_evaluator_definitions)
        + (SELECT count(*) FROM push_evaluator_definition_events)
        + (SELECT count(*) FROM push_evaluator_prompt_definitions)
        + (SELECT count(*) FROM push_evaluator_prompt_versions)
        + (SELECT count(*) FROM push_evaluator_prompt_artifacts)
      INTO residual_rows;

    IF residual_rows <> 0 THEN
        RAISE EXCEPTION
            'project evaluator storage must be empty before V609: % rows',
            residual_rows;
    END IF;

    SELECT count(*)
      INTO invalid_publications
      FROM push_profile_publication_snapshots publication
     WHERE EXISTS (
         SELECT 1
           FROM jsonb_array_elements(
                    publication.publication_snapshot_json
                        -> 'resolvedEvaluators'
                ) evaluator
           LEFT JOIN push_evaluator_template_definitions definition
             ON definition.evaluator_code = evaluator ->> 'evaluatorCode'
           LEFT JOIN push_evaluator_template_versions version
             ON version.evaluator_code = evaluator ->> 'evaluatorCode'
            AND version.id = (
                evaluator -> 'versionBinding' ->> 'evaluatorVersionId'
            )::UUID
          WHERE definition.evaluator_code IS NULL
             OR definition.lifecycle_state <> 'ACTIVE'
             OR version.id IS NULL
     );

    IF invalid_publications <> 0 THEN
        RAISE EXCEPTION
            'non-global evaluator publications remain before V609: %',
            invalid_publications;
    END IF;
END
$$;

-- Preserve the publication-time lifecycle guard, but bind it to the single
-- global catalog and the exact immutable version recorded in the snapshot.
CREATE OR REPLACE FUNCTION guard_push_profile_evaluator_lifecycle()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    invalid_binding RECORD;
BEGIN
    SELECT
        evaluator ->> 'evaluatorCode' AS evaluator_code,
        evaluator -> 'versionBinding' ->> 'evaluatorVersionId'
            AS evaluator_version_id,
        definition.lifecycle_state
      INTO invalid_binding
      FROM jsonb_array_elements(
               NEW.publication_snapshot_json -> 'resolvedEvaluators'
           ) evaluator
      LEFT JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = evaluator ->> 'evaluatorCode'
      LEFT JOIN push_evaluator_template_versions version
        ON version.evaluator_code = evaluator ->> 'evaluatorCode'
       AND version.id = (
           evaluator -> 'versionBinding' ->> 'evaluatorVersionId'
       )::UUID
     WHERE definition.evaluator_code IS NULL
        OR definition.lifecycle_state <> 'ACTIVE'
        OR version.id IS NULL
     LIMIT 1;

    IF FOUND THEN
        RAISE EXCEPTION
            'profile evaluator must bind an ACTIVE global definition and '
            'exact global version: % / % / %',
            invalid_binding.evaluator_code,
            invalid_binding.evaluator_version_id,
            invalid_binding.lifecycle_state
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;

-- One statement lets PostgreSQL resolve only the declared internal foreign
-- keys. CASCADE is intentionally forbidden so an unexpected external
-- dependency fails the migration instead of being deleted implicitly.
DROP TABLE
    push_evaluator_definition_events,
    push_evaluator_definitions,
    push_evaluator_prompt_versions,
    push_evaluator_prompt_artifacts,
    push_evaluator_prompt_definitions;

DROP FUNCTION guard_push_evaluator_definition_mutation();
DROP FUNCTION guard_push_numeric_v2_prompt_labels();

DO $$
BEGIN
    IF to_regclass('public.push_evaluator_definitions') IS NOT NULL
        OR to_regclass('public.push_evaluator_definition_events') IS NOT NULL
        OR to_regclass('public.push_evaluator_prompt_definitions') IS NOT NULL
        OR to_regclass('public.push_evaluator_prompt_versions') IS NOT NULL
        OR to_regclass('public.push_evaluator_prompt_artifacts') IS NOT NULL
    THEN
        RAISE EXCEPTION 'project evaluator storage survived V609';
    END IF;

    IF EXISTS (
        SELECT 1
          FROM push_profile_publication_snapshots publication
         WHERE EXISTS (
             SELECT 1
               FROM jsonb_array_elements(
                        publication.publication_snapshot_json
                            -> 'resolvedEvaluators'
                    ) evaluator
               LEFT JOIN push_evaluator_template_definitions definition
                 ON definition.evaluator_code = evaluator ->> 'evaluatorCode'
               LEFT JOIN push_evaluator_template_versions version
                 ON version.evaluator_code = evaluator ->> 'evaluatorCode'
                AND version.id = (
                    evaluator -> 'versionBinding'
                        ->> 'evaluatorVersionId'
                )::UUID
              WHERE definition.lifecycle_state <> 'ACTIVE'
                 OR version.id IS NULL
         )
    ) THEN
        RAISE EXCEPTION 'invalid global evaluator publication after V609';
    END IF;
END
$$;

COMMENT ON FUNCTION guard_push_profile_evaluator_lifecycle() IS
    'Rejects profile publications unless every evaluator binds one ACTIVE '
    'global definition and an exact immutable global evaluator version.';
