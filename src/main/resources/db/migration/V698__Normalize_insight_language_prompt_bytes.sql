-- V697 used multiline dollar quotes, which preserved one leading and trailing
-- line feed around each calibrated prompt. Publish immutable successors whose
-- bytes exactly match the candidate prompts used by the 165-call calibration.

LOCK TABLE push_evaluator_template_definitions
    IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE insight_language_prompt_bases_v698 ON COMMIT DROP AS
SELECT
    definition.evaluator_code,
    version.id AS base_version_id,
    version.version_number,
    version.content_version,
    version.content_json,
    btrim(version.compiled_prompt) AS normalized_prompt,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM push_evaluator_template_definitions definition
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id
WHERE definition.lifecycle_state = 'ACTIVE'
  AND definition.evaluator_code IN (
      'INSIGHT_RUSSIAN_ORTHOGRAPHY',
      'INSIGHT_RUSSIAN_AGREEMENT',
      'INSIGHT_RUSSIAN_GOVERNMENT',
      'INSIGHT_RUSSIAN_SYNTAX',
      'INSIGHT_RUSSIAN_COLLOCATION'
  );

DO $guard_v698$
BEGIN
    IF (SELECT count(*) FROM insight_language_prompt_bases_v698) <> 5
       OR EXISTS (
            SELECT 1
              FROM insight_language_prompt_bases_v698
             WHERE version_number <> 1
                OR normalized_prompt IS NULL
                OR normalized_prompt = ''
       ) THEN
        RAISE EXCEPTION 'Unexpected insight language prompt base before V698'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v698$;

CREATE TEMP TABLE insight_language_prompt_successors_v698
ON COMMIT DROP AS
SELECT
    source.*,
    gen_random_uuid() AS successor_version_id,
    jsonb_set(
        jsonb_set(
            source.content_json,
            '{rendererConfiguration,promptTemplate}',
            to_jsonb(source.normalized_prompt),
            true
        ),
        '{sourceTrace,sourceClauseIds}',
        (source.content_json #> '{sourceTrace,sourceClauseIds}')
            || jsonb_build_array(
                'SAMOKAT-20260827-INSIGHT-LANGUAGE-OWNER-CALIBRATION-165'
            ),
        true
    ) AS successor_content_json
FROM insight_language_prompt_bases_v698 source;

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
)
SELECT
    successor_version_id,
    evaluator_code,
    2,
    base_version_id,
    content_version,
    successor_content_json,
    normalized_prompt,
    encode(
        digest(convert_to(successor_content_json::text, 'UTF8'), 'sha256'),
        'hex'
    ),
    encode(
        digest(
            convert_to('PQEV1', 'UTF8')
            || int4send(octet_length(convert_to(normalized_prompt, 'UTF8')))
            || convert_to(normalized_prompt, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    model_configuration_json,
    runtime_configuration_json,
    lint_issues_json,
    encode(
        digest(convert_to('v698:' || successor_version_id::text, 'UTF8'),
               'sha256'),
        'hex'
    ),
    encode(
        digest(
            convert_to('v698-request:' || successor_version_id::text, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    'insight-language-prompt-normalization-v698',
    statement_timestamp()
FROM insight_language_prompt_successors_v698;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = source.successor_version_id,
    production_version_id = source.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'insight-language-prompt-normalization-v698',
    updated_at = statement_timestamp()
FROM insight_language_prompt_successors_v698 source
WHERE definition.evaluator_code = source.evaluator_code
  AND definition.current_version_id = source.base_version_id
  AND definition.production_version_id = source.base_version_id;

DO $verify_v698$
DECLARE
    invalid_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM insight_language_prompt_successors_v698 source
      JOIN push_evaluator_template_versions version
        ON version.id = source.successor_version_id
       AND version.base_version_id = source.base_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = source.evaluator_code
       AND definition.current_version_id = source.successor_version_id
       AND definition.production_version_id = source.successor_version_id
       AND definition.lifecycle_state = 'ACTIVE'
     WHERE version.version_number <> 2
        OR version.compiled_prompt <> source.normalized_prompt
        OR version.compiled_prompt <> btrim(version.compiled_prompt)
        OR version.content_json #>> '{rendererConfiguration,promptTemplate}'
               <> version.compiled_prompt
        OR NOT (version.content_json #> '{sourceTrace,sourceClauseIds}')
             ? 'SAMOKAT-20260827-INSIGHT-LANGUAGE-OWNER-CALIBRATION-165'
        OR version.runtime_configuration_json #>>
               '{output,scoreScale,mode}' <> 'CONTINUOUS'
        OR version.compiled_prompt NOT LIKE '%score — последнее поле%';

    IF invalid_count <> 0
       OR (SELECT count(*)
             FROM insight_language_prompt_successors_v698) <> 5 THEN
        RAISE EXCEPTION 'Insight language prompt normalization failed V698 checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v698$;
