-- btrim(text) removes spaces only and therefore V698 retained the surrounding
-- LF bytes. Strip every outer LF/CR/TAB/space explicitly and publish v3.

LOCK TABLE push_evaluator_template_definitions
    IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE insight_language_prompt_bases_v699 ON COMMIT DROP AS
SELECT
    definition.evaluator_code,
    version.id AS base_version_id,
    version.version_number,
    version.content_version,
    version.content_json,
    regexp_replace(
        version.compiled_prompt,
        E'^[\\n\\r\\t ]+|[\\n\\r\\t ]+$',
        '',
        'g'
    ) AS normalized_prompt,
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

DO $guard_v699$
BEGIN
    IF (SELECT count(*) FROM insight_language_prompt_bases_v699) <> 5
       OR EXISTS (
            SELECT 1
              FROM insight_language_prompt_bases_v699
             WHERE version_number <> 2
                OR normalized_prompt IS NULL
                OR normalized_prompt = ''
                OR ascii(left(normalized_prompt, 1)) IN (9, 10, 13, 32)
                OR ascii(right(normalized_prompt, 1)) IN (9, 10, 13, 32)
       ) THEN
        RAISE EXCEPTION 'Unexpected insight language prompt base before V699'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v699$;

CREATE TEMP TABLE insight_language_prompt_successors_v699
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
                'SAMOKAT-20260827-INSIGHT-LANGUAGE-BYTE-EXACT-CALIBRATION'
            ),
        true
    ) AS successor_content_json
FROM insight_language_prompt_bases_v699 source;

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
)
SELECT
    successor_version_id,
    evaluator_code,
    3,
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
        digest(convert_to('v699:' || successor_version_id::text, 'UTF8'),
               'sha256'),
        'hex'
    ),
    encode(
        digest(
            convert_to('v699-request:' || successor_version_id::text, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    'insight-language-byte-exact-v699',
    statement_timestamp()
FROM insight_language_prompt_successors_v699;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = source.successor_version_id,
    production_version_id = source.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'insight-language-byte-exact-v699',
    updated_at = statement_timestamp()
FROM insight_language_prompt_successors_v699 source
WHERE definition.evaluator_code = source.evaluator_code
  AND definition.current_version_id = source.base_version_id
  AND definition.production_version_id = source.base_version_id;

DO $verify_v699$
DECLARE
    invalid_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM insight_language_prompt_successors_v699 source
      JOIN push_evaluator_template_versions version
        ON version.id = source.successor_version_id
       AND version.base_version_id = source.base_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = source.evaluator_code
       AND definition.current_version_id = source.successor_version_id
       AND definition.production_version_id = source.successor_version_id
       AND definition.lifecycle_state = 'ACTIVE'
     WHERE version.version_number <> 3
        OR version.compiled_prompt <> source.normalized_prompt
        OR ascii(left(version.compiled_prompt, 1)) IN (9, 10, 13, 32)
        OR ascii(right(version.compiled_prompt, 1)) IN (9, 10, 13, 32)
        OR version.content_json #>> '{rendererConfiguration,promptTemplate}'
               <> version.compiled_prompt
        OR NOT (version.content_json #> '{sourceTrace,sourceClauseIds}')
             ? 'SAMOKAT-20260827-INSIGHT-LANGUAGE-BYTE-EXACT-CALIBRATION'
        OR version.runtime_configuration_json #>>
               '{output,scoreScale,mode}' <> 'CONTINUOUS'
        OR version.compiled_prompt NOT LIKE '%score — последнее поле%';

    IF invalid_count <> 0
       OR (SELECT count(*)
             FROM insight_language_prompt_successors_v699) <> 5 THEN
        RAISE EXCEPTION 'Byte-exact insight language prompts failed V699 checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v699$;
