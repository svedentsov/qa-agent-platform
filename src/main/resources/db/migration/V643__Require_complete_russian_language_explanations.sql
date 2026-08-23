-- E2E found a deterministic invalid-output loop where the language evaluator
-- returned only "Оценка 1" twice. Publish a concise immutable successor with
-- an explicit complete-sentence contract for a perfect score.

CREATE TEMP TABLE push_russian_explanation_payload_v643 ON COMMIT DROP AS
SELECT
    'TOV_RUSSIAN_LANGUAGE_CORRECTNESS'::VARCHAR(100) AS evaluator_code,
    '78a50074-bdd8-bffe-2310-3c4a9a73c2e0'::UUID AS base_version_id,
    '3cc978db-2025-4fdc-9314-d8dc05d1f87f'::UUID AS successor_version_id,
    version.version_number + 1 AS version_number,
    version.content_version,
    jsonb_set(
        version.content_json,
        '{numericRubric,reasonPolicy}',
        to_jsonb(
            'Только русский язык, одно-два полных предложения до 400 знаков. При score=1 обязательно напишите: «В заголовке и описании нет ошибок русского языка; O=G=L=S=1, оценка 1». Ответы «Оценка 1», «Ошибок нет» и другие сокращённые формулировки невалидны. При score<1 назовите ошибочные единицы, коэффициенты и расчёт. Не используйте JSON или служебные поля внутри reason.'::text
        ),
        false
    ) AS content_json,
    replace(
        version.compiled_prompt,
        'Reason: Reason — по-русски: только русский язык; одно-два предложения до 400 знаков, не менее двух русских слов. Назовите единицы, коэффициенты и расчёт. Пишите «заголовок», «описание», «оценка», не title/description/score/field/quote/context/reference. score<1 — назовите отклонение; score=1 — отсутствие. Без повторов, JSON, примеров и служебных полей. Бренд — в evidence; в reason обобщайте.',
        'Reason: только русский язык, одно-два полных предложения до 400 знаков. При score=1 обязательно напишите: «В заголовке и описании нет ошибок русского языка; O=G=L=S=1, оценка 1». Ответы «Оценка 1», «Ошибок нет» и другие сокращённые формулировки невалидны. При score<1 назовите ошибочные единицы, коэффициенты и расчёт. Не используйте JSON или служебные поля внутри reason.'
    ) AS compiled_prompt,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM push_evaluator_template_versions version
WHERE version.id = '78a50074-bdd8-bffe-2310-3c4a9a73c2e0'::UUID
  AND version.evaluator_code = 'TOV_RUSSIAN_LANGUAGE_CORRECTNESS';

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
)
SELECT
    payload.successor_version_id,
    payload.evaluator_code,
    payload.version_number,
    payload.base_version_id,
    payload.content_version,
    payload.content_json,
    payload.compiled_prompt,
    encode(digest(convert_to(payload.content_json::text, 'UTF8'), 'sha256'), 'hex'),
    encode(
        digest(
            convert_to('PQEV1', 'UTF8')
            || int4send(octet_length(convert_to(payload.compiled_prompt, 'UTF8')))
            || convert_to(payload.compiled_prompt, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    payload.model_configuration_json,
    payload.runtime_configuration_json,
    payload.lint_issues_json,
    encode(digest(convert_to('v643-version-key:' || payload.evaluator_code, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v643-version-request:' || payload.evaluator_code, 'UTF8'), 'sha256'), 'hex'),
    'push-russian-explanation-v643',
    TIMESTAMPTZ '2026-08-25 07:10:00+00'
FROM push_russian_explanation_payload_v643 payload;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'push-russian-explanation-v643',
    updated_at = TIMESTAMPTZ '2026-08-25 07:10:00+00'
FROM push_russian_explanation_payload_v643 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_russian_explanation_v643$
BEGIN
    IF (
        SELECT count(*)
        FROM push_russian_explanation_payload_v643 payload
        JOIN push_evaluator_template_versions version
          ON version.id = payload.successor_version_id
         AND version.evaluator_code = payload.evaluator_code
        JOIN push_evaluator_template_definitions definition
          ON definition.evaluator_code = payload.evaluator_code
        WHERE version.base_version_id = payload.base_version_id
          AND position('В заголовке и описании нет ошибок русского языка' IN version.compiled_prompt) > 0
          AND position('Ответы «Оценка 1», «Ошибок нет»' IN version.compiled_prompt) > 0
          AND char_length(version.compiled_prompt) <= 4000
          AND octet_length(version.compiled_prompt) <= 16384
          AND version.prompt_digest = encode(
              digest(
                  convert_to('PQEV1', 'UTF8')
                  || int4send(octet_length(convert_to(version.compiled_prompt, 'UTF8')))
                  || convert_to(version.compiled_prompt, 'UTF8'),
                  'sha256'
              ),
              'hex'
          )
          AND definition.current_version_id = payload.successor_version_id
          AND definition.production_version_id = payload.successor_version_id
    ) <> 1 THEN
        RAISE EXCEPTION 'Russian-language explanation publication failed'
            USING ERRCODE = '23514';
    END IF;
END
$verify_russian_explanation_v643$;
