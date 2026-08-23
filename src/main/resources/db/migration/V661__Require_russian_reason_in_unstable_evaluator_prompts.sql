-- Five prompts repeatedly produced an English reason or a bare coefficient
-- formula even though the output contract requires a Russian explanation.
-- Publish immutable successors with the language constraint at the very end,
-- immediately next to the JSON field-order reminder.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE push_russian_reason_evaluators_v661 ON COMMIT DROP AS
WITH active_versions AS (
    SELECT
        definition.evaluator_code,
        version.id AS base_version_id,
        gen_random_uuid() AS successor_version_id,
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
          'INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS',
          'TOV_CONCISE_STYLE',
          'TOV_FORMAT_FIT',
          'TOV_FRIENDLY_TONE',
          'TOV_INFORMATION_ORDER'
      )
), strengthened AS (
    SELECT
        active.*,
        E'КОНТРОЛЬ ОБЪЯСНЕНИЯ ПЕРЕД ОТВЕТОМ:\n'
            || E'Поле reason начните словами «Оценка критерия:» и продолжите полным предложением только на русском языке, содержащим не менее двух слов кириллицей. '
            || E'Английские фразы и reason, состоящий только из буквенных коэффициентов, чисел или формулы, запрещены.\n'
            || E'Верните только JSON {"reason":строка,"evidence":массив,"score":число}; поле score должно быть последним.'
            AS language_guard
    FROM active_versions active
), cleaned AS (
    SELECT
        strengthened.*,
        jsonb_set(
            strengthened.content_json,
            '{rendererConfiguration,promptTemplate}',
            to_jsonb(
                strengthened.content_json
                    #>> '{rendererConfiguration,promptTemplate}'
                || E'\n\n'
                || strengthened.language_guard
            ),
            true
        ) AS clean_content_json,
        strengthened.compiled_prompt
            || E'\n\n'
            || strengthened.language_guard AS clean_compiled_prompt
    FROM strengthened
)
SELECT * FROM cleaned;

DO $guard_v661$
DECLARE
    candidate_count integer;
BEGIN
    SELECT count(*)
      INTO candidate_count
      FROM push_russian_reason_evaluators_v661;

    IF candidate_count <> 5 THEN
        RAISE EXCEPTION 'Expected five Russian-reason prompt successors, found %',
            candidate_count
            USING ERRCODE = '23514';
    END IF;
END
$guard_v661$;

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
    payload.content_version,
    payload.clean_content_json,
    payload.clean_compiled_prompt,
    encode(digest(
        convert_to(payload.clean_content_json::text, 'UTF8'),
        'sha256'
    ), 'hex'),
    encode(digest(
        convert_to('PQEV1', 'UTF8')
        || int4send(octet_length(convert_to(
            payload.clean_compiled_prompt,
            'UTF8'
        )))
        || convert_to(payload.clean_compiled_prompt, 'UTF8'),
        'sha256'
    ), 'hex'),
    payload.model_configuration_json,
    payload.runtime_configuration_json,
    payload.lint_issues_json,
    encode(digest(convert_to(
        'v661:' || payload.successor_version_id::text,
        'UTF8'
    ), 'sha256'), 'hex'),
    encode(digest(convert_to(
        'v661-request:' || payload.successor_version_id::text,
        'UTF8'
    ), 'sha256'), 'hex'),
    'require-russian-reason-v661',
    statement_timestamp()
FROM push_russian_reason_evaluators_v661 payload;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'require-russian-reason-v661',
    updated_at = statement_timestamp()
FROM push_russian_reason_evaluators_v661 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_v661$
DECLARE
    invalid_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM push_russian_reason_evaluators_v661 payload
      JOIN push_evaluator_template_versions version
        ON version.id = payload.successor_version_id
       AND version.base_version_id = payload.base_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = payload.evaluator_code
       AND definition.current_version_id = payload.successor_version_id
       AND definition.production_version_id = payload.successor_version_id
     WHERE version.compiled_prompt NOT LIKE
               '%Поле reason начните словами «Оценка критерия:»%'
        OR version.content_json #>> '{rendererConfiguration,promptTemplate}'
               NOT LIKE '%Поле reason начните словами «Оценка критерия:»%'
        OR length(version.compiled_prompt) > 4000
        OR octet_length(version.compiled_prompt) > 16384
        OR EXISTS (
               SELECT 1
                 FROM jsonb_array_elements(
                     COALESCE(
                         version.runtime_configuration_json->'inputs',
                         '[]'::jsonb
                     )
                 ) input
                WHERE input->>'source' IN ('LOCALE', 'CAMPAIGN_TYPE')
           );

    IF invalid_count <> 0 THEN
        RAISE EXCEPTION 'Russian-reason prompt successors failed integrity checks: %',
            invalid_count
            USING ERRCODE = '23514';
    END IF;
END
$verify_v661$;
