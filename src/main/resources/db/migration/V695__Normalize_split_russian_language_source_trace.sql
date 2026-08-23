-- V694 correctly records the owner-isolation calibration clause, but it also
-- appended the calibration fixture digest to three document-source digests.
-- EvaluatorSourceTrace deliberately permits at most three source digests, so
-- the resulting versions could execute but could not be read by the catalog.
-- Publish immutable successors that keep the three source-document digests;
-- the calibration fixture remains traceable through sourceClauseIds.

CREATE TEMP TABLE russian_language_owner_trace_bases_v695 ON COMMIT DROP AS
SELECT
    definition.evaluator_code,
    definition.current_version_id AS base_version_id,
    version.version_number,
    version.content_version,
    version.content_json,
    version.compiled_prompt,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM push_evaluator_template_definitions definition
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id
WHERE definition.lifecycle_state = 'ACTIVE'
  AND definition.evaluator_code IN (
      'TOV_RUSSIAN_ORTHOGRAPHY',
      'TOV_RUSSIAN_AGREEMENT',
      'TOV_RUSSIAN_GOVERNMENT',
      'TOV_RUSSIAN_SYNTAX',
      'TOV_RUSSIAN_COLLOCATION'
  );

DO $guard_v695$
BEGIN
    IF (SELECT count(*) FROM russian_language_owner_trace_bases_v695) <> 5
       OR EXISTS (
            SELECT 1
            FROM russian_language_owner_trace_bases_v695
            WHERE version_number <> 2
               OR jsonb_array_length(
                    content_json #> '{sourceTrace,sourceDigests}'
                  ) <> 4
               OR NOT (content_json #> '{sourceTrace,sourceClauseIds}')
                    ? 'SAMOKAT-20260825-RUSSIAN-SPLIT-CALIBRATION-V1'
       ) THEN
        RAISE EXCEPTION 'Unexpected split owner trace before V695'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v695$;

CREATE TEMP TABLE russian_language_owner_trace_successors_v695
ON COMMIT DROP AS
SELECT
    source.*,
    gen_random_uuid() AS successor_version_id,
    jsonb_set(
        source.content_json,
        '{sourceTrace,sourceDigests}',
        (source.content_json #> '{sourceTrace,sourceDigests}') - 3,
        false
    ) AS successor_content_json
FROM russian_language_owner_trace_bases_v695 source;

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
    compiled_prompt,
    encode(
        digest(convert_to(successor_content_json::text, 'UTF8'), 'sha256'),
        'hex'
    ),
    encode(
        digest(
            convert_to('PQEV1', 'UTF8')
            || int4send(octet_length(convert_to(compiled_prompt, 'UTF8')))
            || convert_to(compiled_prompt, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    model_configuration_json,
    runtime_configuration_json,
    lint_issues_json,
    encode(
        digest(convert_to('v695:' || successor_version_id::text, 'UTF8'), 'sha256'),
        'hex'
    ),
    encode(
        digest(
            convert_to(
                'v695-request:' || successor_version_id::text,
                'UTF8'
            ),
            'sha256'
        ),
        'hex'
    ),
    'russian-language-source-trace-normalization-v695',
    statement_timestamp()
FROM russian_language_owner_trace_successors_v695;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = source.successor_version_id,
    production_version_id = source.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'russian-language-source-trace-normalization-v695',
    updated_at = statement_timestamp()
FROM russian_language_owner_trace_successors_v695 source
WHERE definition.evaluator_code = source.evaluator_code
  AND definition.current_version_id = source.base_version_id
  AND definition.production_version_id = source.base_version_id;

DO $verify_v695$
DECLARE
    invalid_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM russian_language_owner_trace_successors_v695 source
      JOIN push_evaluator_template_versions version
        ON version.id = source.successor_version_id
       AND version.base_version_id = source.base_version_id
     WHERE version.version_number <> 3
        OR version.compiled_prompt <> source.compiled_prompt
        OR jsonb_array_length(
             version.content_json #> '{sourceTrace,sourceDigests}'
           ) <> 3
        OR NOT (version.content_json #> '{sourceTrace,sourceClauseIds}')
             ? 'SAMOKAT-20260825-RUSSIAN-SPLIT-CALIBRATION-V1';

    IF invalid_count <> 0
       OR (SELECT count(*)
             FROM russian_language_owner_trace_successors_v695) <> 5 THEN
        RAISE EXCEPTION 'Split owner trace normalization failed V695 checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v695$;
