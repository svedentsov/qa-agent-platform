-- Remove prompt-label duplication introduced when a policy value already
-- contains the label emitted by the renderer template. This is deliberately
-- mechanical: evaluator meaning, examples, applicability, model and runtime
-- configuration remain unchanged.

CREATE TEMP TABLE prompt_label_definition_snapshot_v731 ON COMMIT DROP AS
SELECT definition.evaluator_code, to_jsonb(definition) AS definition_json
  FROM push_evaluator_template_definitions definition;

CREATE TEMP TABLE prompt_label_base_v731 ON COMMIT DROP AS
SELECT definition.evaluator_code,
       definition.current_version_id AS base_version_id,
       definition.production_version_id AS base_production_version_id,
       definition.definition_revision AS base_definition_revision,
       version.version_number AS base_version_number,
       version.content_version,
       version.content_json AS base_content_json,
       version.compiled_prompt AS base_compiled_prompt,
       version.model_configuration_json,
       version.runtime_configuration_json,
       version.lint_issues_json,
       replace(
           replace(
               version.compiled_prompt,
               'Reason: Reason:',
               'Reason:'
           ),
           'Evidence: Evidence:',
           'Evidence:'
       ) AS cleaned_compiled_prompt
  FROM push_evaluator_template_definitions definition
  JOIN push_evaluator_template_versions version
    ON version.id = definition.current_version_id
 WHERE definition.lifecycle_state = 'ACTIVE'
   AND (
       version.compiled_prompt LIKE '%Reason: Reason:%'
       OR version.compiled_prompt LIKE '%Evidence: Evidence:%'
   );

DO $base_guard_v731$
DECLARE
    invalid_rows text;
BEGIN
    SELECT string_agg(
               source.evaluator_code || ':' || concat_ws(
                   ',',
                   CASE WHEN source.base_version_id IS DISTINCT FROM
                                  source.base_production_version_id
                        THEN 'current-production-drift' END,
                   CASE WHEN source.cleaned_compiled_prompt =
                                  source.base_compiled_prompt
                        THEN 'no-change' END,
                   CASE WHEN EXISTS (
                            SELECT 1
                              FROM push_evaluator_template_versions collision
                             WHERE collision.evaluator_code = source.evaluator_code
                               AND collision.version_number =
                                   source.base_version_number + 1
                        ) THEN 'successor-version-collision' END
               ),
               '; ' ORDER BY source.evaluator_code
           )
      INTO invalid_rows
      FROM prompt_label_base_v731 source
     WHERE source.base_version_id IS DISTINCT FROM
               source.base_production_version_id
        OR source.cleaned_compiled_prompt = source.base_compiled_prompt
        OR EXISTS (
            SELECT 1
              FROM push_evaluator_template_versions collision
             WHERE collision.evaluator_code = source.evaluator_code
               AND collision.version_number = source.base_version_number + 1
        );

    IF invalid_rows IS NOT NULL THEN
        RAISE EXCEPTION
            'V731 prompt-label cleanup base is invalid: %',
            invalid_rows
            USING ERRCODE = '23514';
    END IF;
END
$base_guard_v731$;

CREATE TEMP TABLE prompt_label_successor_v731 ON COMMIT DROP AS
SELECT source.*,
       gen_random_uuid() AS successor_version_id,
       jsonb_set(
           source.base_content_json,
           '{rendererConfiguration,promptTemplate}',
           to_jsonb(source.cleaned_compiled_prompt),
           true
       ) AS successor_content_json
  FROM prompt_label_base_v731 source;

DO $construction_guard_v731$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM prompt_label_successor_v731 source
         WHERE source.cleaned_compiled_prompt LIKE '%Reason: Reason:%'
            OR source.cleaned_compiled_prompt LIKE '%Evidence: Evidence:%'
            OR source.successor_content_json #>>
                   '{rendererConfiguration,promptTemplate}' IS DISTINCT FROM
                   source.cleaned_compiled_prompt
            OR (
                source.successor_content_json
                    #- '{rendererConfiguration,promptTemplate}'
               ) IS DISTINCT FROM (
                source.base_content_json
                    #- '{rendererConfiguration,promptTemplate}'
               )
            OR source.cleaned_compiled_prompt IS DISTINCT FROM replace(
                replace(
                    source.base_compiled_prompt,
                    'Reason: Reason:',
                    'Reason:'
                ),
                'Evidence: Evidence:',
                'Evidence:'
            )
            OR octet_length(convert_to(
                   source.cleaned_compiled_prompt,
                   'UTF8'
               )) + 9 > 16384
    ) THEN
        RAISE EXCEPTION
            'V731 prompt-label cleanup changed content outside exact labels'
            USING ERRCODE = '23514';
    END IF;
END
$construction_guard_v731$;

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
)
SELECT source.successor_version_id,
       source.evaluator_code,
       source.base_version_number + 1,
       source.base_version_id,
       source.content_version,
       source.successor_content_json,
       source.cleaned_compiled_prompt,
       encode(
           digest(
               convert_to(source.successor_content_json::text, 'UTF8'),
               'sha256'
           ),
           'hex'
       ),
       encode(
           digest(
               convert_to('PQEV1', 'UTF8')
               || int4send(octet_length(convert_to(
                   source.cleaned_compiled_prompt,
                   'UTF8'
               )))
               || convert_to(source.cleaned_compiled_prompt, 'UTF8'),
               'sha256'
           ),
           'hex'
       ),
       source.model_configuration_json,
       source.runtime_configuration_json,
       source.lint_issues_json,
       encode(
           digest(
               convert_to(
                   'v731:' || source.successor_version_id::text,
                   'UTF8'
               ),
               'sha256'
           ),
           'hex'
       ),
       encode(
           digest(
               convert_to(
                   'v731-request:' || source.successor_version_id::text,
                   'UTF8'
               ),
               'sha256'
           ),
           'hex'
       ),
       'prompt-label-cleanup-v731',
       statement_timestamp()
  FROM prompt_label_successor_v731 source;

UPDATE push_evaluator_template_definitions definition
   SET current_version_id = source.successor_version_id,
       production_version_id = source.successor_version_id,
       definition_revision = definition.definition_revision + 1,
       updated_by = 'prompt-label-cleanup-v731',
       updated_at = statement_timestamp()
  FROM prompt_label_successor_v731 source
 WHERE definition.evaluator_code = source.evaluator_code
   AND definition.current_version_id = source.base_version_id
   AND definition.production_version_id = source.base_production_version_id
   AND definition.definition_revision = source.base_definition_revision;

DO $verify_v731$
DECLARE
    invalid_rows text;
BEGIN
    SELECT string_agg(
               source.evaluator_code || ':' || concat_ws(
                   ',',
                   CASE WHEN successor.version_number <>
                                  source.base_version_number + 1
                        THEN 'version' END,
                   CASE WHEN successor.base_version_id <>
                                  source.base_version_id
                        THEN 'lineage' END,
                   CASE WHEN successor.compiled_prompt <>
                                  source.cleaned_compiled_prompt
                        THEN 'prompt' END,
                   CASE WHEN successor.content_json IS DISTINCT FROM
                                  source.successor_content_json
                        THEN 'content' END,
                   CASE WHEN successor.model_configuration_json IS DISTINCT FROM
                                  source.model_configuration_json
                        THEN 'model' END,
                   CASE WHEN successor.runtime_configuration_json IS DISTINCT FROM
                                  source.runtime_configuration_json
                        THEN 'runtime' END,
                   CASE WHEN successor.lint_issues_json IS DISTINCT FROM
                                  source.lint_issues_json
                        THEN 'lint' END,
                   CASE WHEN definition.current_version_id <>
                                  source.successor_version_id
                              OR definition.production_version_id <>
                                  source.successor_version_id
                        THEN 'definition-head' END
               ),
               '; ' ORDER BY source.evaluator_code
           )
      INTO invalid_rows
      FROM prompt_label_successor_v731 source
      JOIN push_evaluator_template_versions successor
        ON successor.id = source.successor_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = source.evaluator_code
     WHERE successor.version_number <> source.base_version_number + 1
        OR successor.base_version_id <> source.base_version_id
        OR successor.compiled_prompt <> source.cleaned_compiled_prompt
        OR successor.content_json IS DISTINCT FROM
              source.successor_content_json
        OR successor.content_json #>>
              '{rendererConfiguration,promptTemplate}' IS DISTINCT FROM
              successor.compiled_prompt
        OR successor.model_configuration_json IS DISTINCT FROM
              source.model_configuration_json
        OR successor.runtime_configuration_json IS DISTINCT FROM
              source.runtime_configuration_json
        OR successor.lint_issues_json IS DISTINCT FROM
              source.lint_issues_json
        OR successor.content_digest <> encode(
              digest(
                  convert_to(successor.content_json::text, 'UTF8'),
                  'sha256'
              ),
              'hex'
        )
        OR successor.prompt_digest <> encode(
              digest(
                  convert_to('PQEV1', 'UTF8')
                  || int4send(octet_length(convert_to(
                      successor.compiled_prompt,
                      'UTF8'
                  )))
                  || convert_to(successor.compiled_prompt, 'UTF8'),
                  'sha256'
              ),
              'hex'
        )
        OR definition.current_version_id <> source.successor_version_id
        OR definition.production_version_id <> source.successor_version_id
        OR definition.definition_revision <>
              source.base_definition_revision + 1;

    IF invalid_rows IS NOT NULL
       OR EXISTS (
            SELECT 1
              FROM push_evaluator_template_definitions definition
              JOIN push_evaluator_template_versions version
                ON version.id = definition.current_version_id
             WHERE definition.lifecycle_state = 'ACTIVE'
               AND (
                   version.compiled_prompt LIKE '%Reason: Reason:%'
                   OR version.compiled_prompt LIKE '%Evidence: Evidence:%'
               )
       )
       OR EXISTS (
            SELECT 1
              FROM prompt_label_definition_snapshot_v731 snapshot
              JOIN push_evaluator_template_definitions definition
                USING (evaluator_code)
             WHERE NOT EXISTS (
                       SELECT 1
                         FROM prompt_label_successor_v731 target
                        WHERE target.evaluator_code = snapshot.evaluator_code
                   )
               AND to_jsonb(definition) IS DISTINCT FROM
                   snapshot.definition_json
       )
       OR EXISTS (
            SELECT 1
              FROM prompt_label_definition_snapshot_v731 snapshot
              JOIN push_evaluator_template_definitions definition
                USING (evaluator_code)
              JOIN prompt_label_successor_v731 target
                USING (evaluator_code)
             WHERE (
                       to_jsonb(definition)
                       - ARRAY[
                           'current_version_id',
                           'production_version_id',
                           'definition_revision',
                           'updated_by',
                           'updated_at'
                         ]
                   ) IS DISTINCT FROM (
                       snapshot.definition_json
                       - ARRAY[
                           'current_version_id',
                           'production_version_id',
                           'definition_revision',
                           'updated_by',
                           'updated_at'
                         ]
                   )
       ) THEN
        RAISE EXCEPTION
            'V731 prompt-label cleanup verification failed: %',
            coalesce(invalid_rows, '<definition or duplicate guard>')
            USING ERRCODE = '23514';
    END IF;
END
$verify_v731$;
