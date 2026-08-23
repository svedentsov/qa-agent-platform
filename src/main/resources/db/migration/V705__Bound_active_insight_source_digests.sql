-- The five split insight-language owners retained four source digests while
-- the public source-trace contract permits at most three. Keep the normative
-- editorial source and the two newest Samokat feedback datasets. Preserve the
-- calibrated prompt bytes and immutable history by publishing successors.

LOCK TABLE push_evaluator_template_definitions
    IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE insight_source_digest_base_v705 ON COMMIT DROP AS
SELECT
    definition.evaluator_code,
    version.id AS base_version_id,
    version.version_number,
    version.content_version,
    version.content_json,
    version.compiled_prompt,
    version.prompt_digest,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM push_evaluator_template_definitions definition
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id
WHERE definition.lifecycle_state = 'ACTIVE'
  AND definition.evaluator_code = ANY (ARRAY[
      'INSIGHT_RUSSIAN_AGREEMENT',
      'INSIGHT_RUSSIAN_COLLOCATION',
      'INSIGHT_RUSSIAN_GOVERNMENT',
      'INSIGHT_RUSSIAN_ORTHOGRAPHY',
      'INSIGHT_RUSSIAN_SYNTAX'
  ]::varchar[]);

DO $guard_v705$
DECLARE
    invalid_active_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_active_count
      FROM push_evaluator_template_definitions definition
      JOIN push_evaluator_template_versions version
        ON version.id = definition.production_version_id
     WHERE definition.lifecycle_state = 'ACTIVE'
       AND jsonb_array_length(
           version.content_json #> '{sourceTrace,sourceDigests}'
       ) > 3;

    IF invalid_active_count <> 5
       OR (SELECT count(*) FROM insight_source_digest_base_v705) <> 5
       OR EXISTS (
            SELECT 1
              FROM insight_source_digest_base_v705
             WHERE jsonb_array_length(
                 content_json #> '{sourceTrace,sourceDigests}'
             ) <> 4
       ) THEN
        RAISE EXCEPTION 'Unexpected active insight source digest gap before V705'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v705$;

CREATE TEMP TABLE insight_source_digest_successor_v705 ON COMMIT DROP AS
SELECT
    source.*,
    gen_random_uuid() AS successor_version_id,
    jsonb_set(
        jsonb_set(
            source.content_json,
            '{sourceTrace,sourceDigests}',
            jsonb_build_array(
                '82f3c6cf55eb96de4958e46fe5d55f125c24939f86cf3291135cc9f3cd45edab',
                'cd11895c44ed0e79382e313a8ff1d956b98c0440a172a3994572894d9766d7a2',
                '9ef853f136b040283cf14d3a08dc0184a7d7ce71726a56180d7cb4ce35988b8c'
            ),
            false
        ),
        '{sourceTrace,sourceClauseIds}',
        coalesce(source.content_json #> '{sourceTrace,sourceClauseIds}', '[]'::jsonb)
            || jsonb_build_array('SAMOKAT-20260827-SOURCE-DIGEST-BOUND-V705'),
        true
    ) AS successor_content_json
FROM insight_source_digest_base_v705 source;

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
)
SELECT
    successor_version_id,
    evaluator_code,
    version_number + 1,
    base_version_id,
    content_version,
    successor_content_json,
    compiled_prompt,
    encode(
        digest(convert_to(successor_content_json::text, 'UTF8'), 'sha256'),
        'hex'
    ),
    prompt_digest,
    model_configuration_json,
    runtime_configuration_json,
    lint_issues_json,
    encode(
        digest(convert_to('v705:' || successor_version_id::text, 'UTF8'), 'sha256'),
        'hex'
    ),
    encode(
        digest(
            convert_to('v705-request:' || successor_version_id::text, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    'insight-source-digest-bound-v705',
    statement_timestamp()
FROM insight_source_digest_successor_v705;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = source.successor_version_id,
    production_version_id = source.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'insight-source-digest-bound-v705',
    updated_at = statement_timestamp()
FROM insight_source_digest_successor_v705 source
WHERE definition.evaluator_code = source.evaluator_code
  AND definition.current_version_id = source.base_version_id
  AND definition.production_version_id = source.base_version_id;

DO $verify_v705$
DECLARE
    remaining_invalid_count integer;
BEGIN
    SELECT count(*)
      INTO remaining_invalid_count
      FROM push_evaluator_template_definitions definition
      JOIN push_evaluator_template_versions version
        ON version.id = definition.production_version_id
     WHERE definition.lifecycle_state = 'ACTIVE'
       AND jsonb_array_length(
           version.content_json #> '{sourceTrace,sourceDigests}'
       ) > 3;

    IF remaining_invalid_count <> 0
       OR (SELECT count(*) FROM insight_source_digest_successor_v705) <> 5
       OR EXISTS (
            SELECT 1
              FROM insight_source_digest_successor_v705 source
              JOIN push_evaluator_template_versions version
                ON version.id = source.successor_version_id
               AND version.base_version_id = source.base_version_id
              JOIN push_evaluator_template_definitions definition
                ON definition.evaluator_code = source.evaluator_code
               AND definition.current_version_id = source.successor_version_id
               AND definition.production_version_id = source.successor_version_id
               AND definition.lifecycle_state = 'ACTIVE'
             WHERE version.version_number <> source.version_number + 1
                OR version.compiled_prompt <> source.compiled_prompt
                OR version.prompt_digest <> source.prompt_digest
                OR version.content_digest <> encode(
                    digest(
                        convert_to(version.content_json::text, 'UTF8'),
                        'sha256'
                    ),
                    'hex'
                )
                OR jsonb_array_length(
                    version.content_json #> '{sourceTrace,sourceDigests}'
                ) <> 3
                OR NOT (version.content_json #> '{sourceTrace,sourceDigests}')
                    ? '82f3c6cf55eb96de4958e46fe5d55f125c24939f86cf3291135cc9f3cd45edab'
                OR NOT (version.content_json #> '{sourceTrace,sourceDigests}')
                    ? 'cd11895c44ed0e79382e313a8ff1d956b98c0440a172a3994572894d9766d7a2'
                OR NOT (version.content_json #> '{sourceTrace,sourceDigests}')
                    ? '9ef853f136b040283cf14d3a08dc0184a7d7ce71726a56180d7cb4ce35988b8c'
                OR NOT (version.content_json #> '{sourceTrace,sourceClauseIds}')
                    ? 'SAMOKAT-20260827-SOURCE-DIGEST-BOUND-V705'
       ) THEN
        RAISE EXCEPTION 'Active insight source digest repair failed V705 checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v705$;
