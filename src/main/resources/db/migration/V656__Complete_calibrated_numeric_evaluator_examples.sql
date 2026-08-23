-- V654 and V655 intentionally replaced examples while calibrating observed
-- failures, but a numeric evaluator contract requires GOOD, BAD and BOUNDARY
-- examples. Publish immutable successors with the missing boundary anchors.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE push_numeric_examples_v656 ON COMMIT DROP AS
SELECT
    version.evaluator_code,
    version.id AS base_version_id,
    CASE version.evaluator_code
        WHEN 'TOV_FORMAT_FIT'
            THEN '64c365ca-475b-4c6f-a3ea-c271dfd715b9'::uuid
        WHEN 'TOV_WORD_REPETITION'
            THEN '4c9002fd-f546-44b7-b45f-c0f3298bf3cc'::uuid
    END AS successor_version_id,
    jsonb_set(
        version.content_json,
        '{examples}',
        (version.content_json->'examples') || jsonb_build_array(
            CASE version.evaluator_code
                WHEN 'TOV_FORMAT_FIT' THEN jsonb_build_object(
                    'kind', 'BOUNDARY',
                    'title', 'Скучное в прошлом',
                    'description', 'Йогурт с лимоном и десерт экзотик микс',
                    'context', '{}'::jsonb,
                    'expectedOutcome', null,
                    'expectedReasonCodes', '[]'::jsonb,
                    'expectedEvidence', jsonb_build_array(
                        jsonb_build_object(
                            'field', 'title',
                            'exactExcerpt', 'Скучное в прошлом'
                        )
                    ),
                    'expectedScore', 0.75,
                    'expectedReason',
                        'Части связаны темой необычного десерта, но заголовок раскрыт косвенно: T=1, C=1, S=0,5, P=0,5, итоговая оценка 0,75.'
                )
                WHEN 'TOV_WORD_REPETITION' THEN jsonb_build_object(
                    'kind', 'BOUNDARY',
                    'title', 'Сладко к чаю 🍯',
                    'description',
                        'Медовые торты, пирожные и шоколад к вашему чаю',
                    'context', '{}'::jsonb,
                    'expectedOutcome', null,
                    'expectedReasonCodes', '[]'::jsonb,
                    'expectedEvidence', jsonb_build_array(
                        jsonb_build_object(
                            'field', 'title',
                            'exactExcerpt', 'чаю'
                        ),
                        jsonb_build_object(
                            'field', 'description',
                            'exactExcerpt', 'чаю'
                        )
                    ),
                    'expectedScore', 0.75,
                    'expectedReason',
                        'Повторяется только содержательное слово «чаю», а описание добавляет три новых товарных блока; итоговая оценка 0,75.'
                )
            END
        ),
        true
    ) AS content_json,
    version.compiled_prompt,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM push_evaluator_template_versions version
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = version.evaluator_code
 AND definition.current_version_id = version.id
 AND definition.production_version_id = version.id
WHERE (version.evaluator_code = 'TOV_FORMAT_FIT'
       AND version.id = '4f8eed55-0ec3-456f-a995-172c97b32762'::uuid)
   OR (version.evaluator_code = 'TOV_WORD_REPETITION'
       AND version.id = '8c8d0f84-16a1-492e-87fb-bbdf6b4ed698'::uuid);

DO $guard_v656$
BEGIN
    IF (SELECT count(*) FROM push_numeric_examples_v656) <> 2 THEN
        RAISE EXCEPTION 'Expected two active calibrated numeric evaluators'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v656$;

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
)
SELECT
    payload.successor_version_id,
    payload.evaluator_code,
    (SELECT max(candidate.version_number) + 1
       FROM push_evaluator_template_versions candidate
      WHERE candidate.evaluator_code = payload.evaluator_code),
    payload.base_version_id,
    base.content_version,
    payload.content_json,
    payload.compiled_prompt,
    encode(digest(convert_to(payload.content_json::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('PQEV1', 'UTF8')
        || int4send(octet_length(convert_to(payload.compiled_prompt, 'UTF8')))
        || convert_to(payload.compiled_prompt, 'UTF8'), 'sha256'), 'hex'),
    payload.model_configuration_json,
    payload.runtime_configuration_json,
    payload.lint_issues_json,
    encode(digest(convert_to(
        'v656:' || payload.successor_version_id::text,
        'UTF8'
    ), 'sha256'), 'hex'),
    encode(digest(convert_to(
        'v656-request:' || payload.successor_version_id::text,
        'UTF8'
    ), 'sha256'), 'hex'),
    'reasoning-on-e2e-v656',
    statement_timestamp()
FROM push_numeric_examples_v656 payload
JOIN push_evaluator_template_versions base ON base.id = payload.base_version_id;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'reasoning-on-e2e-v656',
    updated_at = statement_timestamp()
FROM push_numeric_examples_v656 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_v656$
DECLARE
    invalid_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM push_numeric_examples_v656 payload
      JOIN push_evaluator_template_versions version
        ON version.id = payload.successor_version_id
       AND version.base_version_id = payload.base_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = payload.evaluator_code
       AND definition.current_version_id = payload.successor_version_id
       AND definition.production_version_id = payload.successor_version_id
     WHERE char_length(version.compiled_prompt) > 4000
        OR octet_length(version.compiled_prompt) > 16384
        OR jsonb_array_length(version.content_json->'examples') < 3
        OR NOT ((SELECT array_agg(example->>'kind')
                   FROM jsonb_array_elements(
                       version.content_json->'examples'
                   ) example)
                @> ARRAY['GOOD', 'BAD', 'BOUNDARY']::text[]);

    IF invalid_count <> 0 THEN
        RAISE EXCEPTION 'Calibrated numeric successors failed integrity checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v656$;
