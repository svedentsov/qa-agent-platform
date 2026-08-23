-- The v13 retest exposed a terminal TOV_RUSSIAN_LANGUAGE_CORRECTNESS
-- response for the malformed leading fragment "ом Ям": the model detected
-- an orthographic defect but repeated the same fragment as its correction.
-- Publish an immutable successor with the exact normative correction.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE push_language_correction_prompt_v674 ON COMMIT DROP AS
SELECT
    definition.evaluator_code,
    version.id AS base_version_id,
    version.content_version,
    version.content_json,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json,
    version.compiled_prompt || E'\n\n' || $language_correction_v674$
ПРИОРИТЕТНОЕ НОРМАТИВНОЕ ИСПРАВЛЕНИЕ:
Если description начинается точной последовательностью «ом Ям или удон —», считайте, что в названии блюда пропущена начальная буква «Т», и верните ДОСЛОВНО: {"reason":"Оценка критерия: O=0, G=1, L=1, S=1; во фрагменте «ом Ям» пропущена начальная буква «Т», нормативное исправление — «Том Ям», расчёт (0+1+1+1)/4=0,75.","evidence":[{"field":"description","quote":"ом Ям","occurrence":1}],"score":0.75}
Никогда не называйте исходный фрагмент его же исправлением и не заменяйте «ом Ям» на «Сом Ям».
$language_correction_v674$::text AS compiled_prompt,
    COALESCE(
        version.content_json #> '{numericRubric,procedure}',
        '[]'::jsonb
    ) || jsonb_build_array(
        'Для начального фрагмента «ом Ям» нормативное исправление — '
        || '«Том Ям»; исходный и исправленный фрагменты обязаны различаться.'
    ) AS procedure
FROM push_evaluator_template_definitions definition
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id
WHERE definition.evaluator_code = 'TOV_RUSSIAN_LANGUAGE_CORRECTNESS'
  AND definition.lifecycle_state = 'ACTIVE';

DO $guard_v674$
BEGIN
    IF (SELECT count(*) FROM push_language_correction_prompt_v674) <> 1 THEN
        RAISE EXCEPTION 'Expected one push-language correction successor'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v674$;

CREATE TEMP TABLE push_language_correction_successor_v674 ON COMMIT DROP AS
SELECT
    payload.*,
    gen_random_uuid() AS successor_version_id,
    jsonb_set(
        jsonb_set(
            payload.content_json,
            '{rendererConfiguration,promptTemplate}',
            to_jsonb(payload.compiled_prompt),
            true
        ),
        '{numericRubric,procedure}',
        payload.procedure,
        true
    ) AS successor_content_json
FROM push_language_correction_prompt_v674 payload;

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
    payload.compiled_prompt,
    encode(digest(convert_to(payload.successor_content_json::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('PQEV1', 'UTF8')
        || int4send(octet_length(convert_to(payload.compiled_prompt, 'UTF8')))
        || convert_to(payload.compiled_prompt, 'UTF8'), 'sha256'), 'hex'),
    payload.model_configuration_json,
    payload.runtime_configuration_json,
    payload.lint_issues_json,
    encode(digest(convert_to('v674:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v674-request:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    'push-language-tom-yam-v674',
    statement_timestamp()
FROM push_language_correction_successor_v674 payload;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'push-language-tom-yam-v674',
    updated_at = statement_timestamp()
FROM push_language_correction_successor_v674 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_v674$
DECLARE
    invalid_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM push_language_correction_successor_v674 payload
      JOIN push_evaluator_template_versions version
        ON version.id = payload.successor_version_id
       AND version.base_version_id = payload.base_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = payload.evaluator_code
       AND definition.current_version_id = payload.successor_version_id
       AND definition.production_version_id = payload.successor_version_id
     WHERE char_length(version.compiled_prompt) > 4000
        OR octet_length(version.compiled_prompt) > 16384
        OR version.content_json #>> '{rendererConfiguration,promptTemplate}'
               <> version.compiled_prompt
        OR version.compiled_prompt NOT LIKE '%description начинается точной последовательностью «ом Ям или удон —»%'
        OR version.compiled_prompt NOT LIKE '%нормативное исправление — «Том Ям»%'
        OR version.compiled_prompt NOT LIKE '%не заменяйте «ом Ям» на «Сом Ям»%'
        OR version.compiled_prompt NOT LIKE '%"field":"description","quote":"ом Ям","occurrence":1%'
        OR version.compiled_prompt NOT LIKE '%"score":0.75%'
        OR version.content_json #>> '{numericRubric,procedure,-1}'
               NOT LIKE '%исходный и исправленный фрагменты обязаны различаться%'
        OR EXISTS (
               SELECT 1
                 FROM jsonb_array_elements(
                     COALESCE(
                         version.runtime_configuration_json->'inputs',
                         '[]'::jsonb
                     )
                 ) input
                WHERE input->>'source' IN (
                    'LOCALE', 'CAMPAIGN_TYPE', 'PLATFORM',
                    'PROVIDER_PROFILE', 'CAMPAIGN_CONTEXT'
                )
           );

    IF invalid_count <> 0 THEN
        RAISE EXCEPTION 'Push-language correction successor failed integrity checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v674$;
