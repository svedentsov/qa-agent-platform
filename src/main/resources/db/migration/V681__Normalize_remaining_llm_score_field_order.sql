-- Keep the visible prompt aligned with the already pinned numeric output
-- schema. These are the last active LLM evaluators whose example JSON still
-- placed score before the explanation and evidence.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE score_last_bases_v681 ON COMMIT DROP AS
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
WHERE definition.lifecycle_state = 'ACTIVE'
  AND definition.evaluator_code IN (
      'TOV_PERSONALIZATION_CONFIDENCE',
      'TOV_SENSITIVE_INFERENCE_DISCLOSURE'
  )
  AND version.runtime_configuration_json->>'mechanism' = 'LLM';

DO $guard_v681$
BEGIN
    IF (SELECT count(*) FROM score_last_bases_v681) <> 2 THEN
        RAISE EXCEPTION 'Expected two active LLM score-order bases'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v681$;

CREATE TEMP TABLE score_last_successors_v681 ON COMMIT DROP AS
WITH normalized AS (
    SELECT
        base.*,
        gen_random_uuid() AS successor_version_id,
        replace(
            base.compiled_prompt,
            '{"results":[{"score":1,"reason":"Формулировка подтверждается наблюдаемым сигналом пользователя.","evidence":[]}]}',
            '{"results":[{"reason":"Формулировка подтверждается наблюдаемым сигналом пользователя.","evidence":[],"score":1}]}'
        )
        || E'\nФИНАЛЬНЫЙ ПОРЯДОК РАССУЖДЕНИЯ И ОТВЕТА: сначала сформулируйте reason, затем выберите evidence и только после этого определите score. Верните только JSON {"results":[{"reason":строка,"evidence":массив,"score":число}]}; поле score должно быть последним. Без иных полей.'
            AS successor_prompt
    FROM score_last_bases_v681 base
), with_content AS (
    SELECT
        normalized.*,
        jsonb_set(
            jsonb_set(
                normalized.content_json,
                '{numericRubric,procedure}',
                COALESCE(
                    normalized.content_json #> '{numericRubric,procedure}',
                    '[]'::jsonb
                ) || jsonb_build_array(
                    'Сначала сформулируйте reason, затем выберите evidence '
                    || 'и только после этого определите score; score — '
                    || 'последнее поле JSON.'
                ),
                true
            ),
            '{rendererConfiguration,promptTemplate}',
            to_jsonb(normalized.successor_prompt),
            true
        ) AS successor_content_json
    FROM normalized
)
SELECT * FROM with_content;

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
    payload.successor_content_json,
    payload.successor_prompt,
    encode(digest(convert_to(payload.successor_content_json::text, 'UTF8'),
                  'sha256'), 'hex'),
    encode(digest(convert_to('PQEV1', 'UTF8')
        || int4send(octet_length(convert_to(payload.successor_prompt, 'UTF8')))
        || convert_to(payload.successor_prompt, 'UTF8'), 'sha256'), 'hex'),
    payload.model_configuration_json,
    payload.runtime_configuration_json,
    payload.lint_issues_json,
    encode(digest(convert_to('v681:' || payload.successor_version_id::text,
                             'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v681-request:'
        || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    'normalize-llm-score-order-v681',
    statement_timestamp()
FROM score_last_successors_v681 payload;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'normalize-llm-score-order-v681',
    updated_at = statement_timestamp()
FROM score_last_successors_v681 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_v681$
DECLARE
    invalid_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM score_last_successors_v681 payload
      JOIN push_evaluator_template_versions version
        ON version.id = payload.successor_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = payload.evaluator_code
       AND definition.current_version_id = version.id
       AND definition.production_version_id = version.id
     WHERE version.base_version_id <> payload.base_version_id
        OR version.content_json #>> '{rendererConfiguration,promptTemplate}'
               <> version.compiled_prompt
        OR version.compiled_prompt NOT LIKE '%score должно быть последним%'
        OR version.compiled_prompt LIKE '%{"score":1,"reason"%'
        OR version.compiled_prompt NOT LIKE '%только по-русски%'
        OR version.runtime_configuration_json->>'mechanism' <> 'LLM'
        OR version.runtime_configuration_json #>>
               '{output,scoreScale,mode}' <> 'CONTINUOUS'
        OR octet_length(version.compiled_prompt) > 16384;

    IF invalid_count <> 0 THEN
        RAISE EXCEPTION 'Remaining LLM score-order successors failed checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v681$;
