-- The numeric evaluator content contract requires GOOD, BAD and BOUNDARY
-- calibration examples.  V682 deliberately replaced record-level anchors with
-- structural minimal pairs, but accidentally left only GOOD/BAD kinds.  Clone
-- the immutable production version and add one unrelated boundary example.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE russian_language_boundary_base_v685 ON COMMIT DROP AS
SELECT
    definition.evaluator_code,
    version.id AS base_version_id,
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
WHERE definition.evaluator_code = 'TOV_RUSSIAN_LANGUAGE_CORRECTNESS'
  AND definition.lifecycle_state = 'ACTIVE';

DO $guard_v685$
BEGIN
    IF (SELECT count(*) FROM russian_language_boundary_base_v685) <> 1 THEN
        RAISE EXCEPTION 'Expected one active Russian language evaluator base'
            USING ERRCODE = '23514';
    END IF;
    IF EXISTS (
        SELECT 1
          FROM russian_language_boundary_base_v685 base
         WHERE jsonb_path_exists(
             base.content_json,
             '$.examples[*] ? (@.kind == "BOUNDARY")'
         )
    ) THEN
        RAISE EXCEPTION 'Russian language evaluator already has a boundary example'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v685$;

CREATE TEMP TABLE russian_language_boundary_successor_v685 ON COMMIT DROP AS
SELECT
    base.*,
    gen_random_uuid() AS successor_version_id,
    jsonb_set(
        base.content_json,
        '{examples}',
        (base.content_json -> 'examples') || jsonb_build_array(
            jsonb_build_object(
                'kind', 'BOUNDARY',
                'title', 'Кофе к началу дня',
                'description', 'Выберите напиток для утра',
                'context', '{}'::jsonb,
                'expectedOutcome', NULL,
                'expectedReasonCodes', '[]'::jsonb,
                'expectedEvidence', jsonb_build_array(
                    jsonb_build_object(
                        'field', 'description',
                        'exactExcerpt', 'для утра'
                    )
                ),
                'expectedScore', 0.86,
                'expectedReason',
                    'Сочетание понятно, но естественнее сказать «к утру».'
            )
        ),
        true
    ) AS successor_content_json
FROM russian_language_boundary_base_v685 base;

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
)
SELECT
    successor_version_id,
    evaluator_code,
    (SELECT max(candidate.version_number) + 1
       FROM push_evaluator_template_versions candidate
      WHERE candidate.evaluator_code = source.evaluator_code),
    base_version_id,
    content_version,
    successor_content_json,
    compiled_prompt,
    encode(digest(convert_to(successor_content_json::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('PQEV1', 'UTF8')
        || int4send(octet_length(convert_to(compiled_prompt, 'UTF8')))
        || convert_to(compiled_prompt, 'UTF8'), 'sha256'), 'hex'),
    model_configuration_json,
    runtime_configuration_json,
    lint_issues_json,
    encode(digest(convert_to('v685:' || successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v685-request:' || successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    'russian-language-boundary-calibration-v685',
    statement_timestamp()
FROM russian_language_boundary_successor_v685 source;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = source.successor_version_id,
    production_version_id = source.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'russian-language-boundary-calibration-v685',
    updated_at = statement_timestamp()
FROM russian_language_boundary_successor_v685 source
WHERE definition.evaluator_code = source.evaluator_code
  AND definition.current_version_id = source.base_version_id
  AND definition.production_version_id = source.base_version_id;

DO $verify_v685$
DECLARE
    invalid_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM russian_language_boundary_successor_v685 source
      JOIN push_evaluator_template_versions version
        ON version.id = source.successor_version_id
       AND version.base_version_id = source.base_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = source.evaluator_code
       AND definition.current_version_id = source.successor_version_id
       AND definition.production_version_id = source.successor_version_id
     WHERE jsonb_array_length(version.content_json -> 'examples') <> 7
        OR NOT jsonb_path_exists(
            version.content_json,
            '$.examples[*] ? (@.kind == "GOOD")'
        )
        OR NOT jsonb_path_exists(
            version.content_json,
            '$.examples[*] ? (@.kind == "BAD")'
        )
        OR NOT jsonb_path_exists(
            version.content_json,
            '$.examples[*] ? (@.kind == "BOUNDARY")'
        )
        OR version.compiled_prompt <> source.compiled_prompt;

    IF invalid_count <> 0 THEN
        RAISE EXCEPTION 'Russian language boundary successor verification failed'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v685$;

