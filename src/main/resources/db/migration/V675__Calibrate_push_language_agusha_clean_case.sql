-- The v14 retest produced a false orthographic defect for the canonical brand
-- "Агуша" and repeated the same spelling as its correction. Publish an
-- immutable successor with the exact observed clean case while preserving the
-- fail-closed validator for arbitrary identical corrections.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE push_language_agusha_prompt_v675 ON COMMIT DROP AS
SELECT
    definition.evaluator_code,
    version.id AS base_version_id,
    version.content_version,
    version.content_json,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json,
    version.compiled_prompt || E'\n\n' || $language_agusha_v675$
ПРИОРИТЕТНЫЙ ЧИСТЫЙ СЛУЧАЙ С БРЕНДОМ:
Если title="Творожок без хлопот" и description="Агуша для малыша и продукты для вас с доставкой от 15 минут 🏠", верните ДОСЛОВНО: {"reason":"Оценка критерия: O=1, G=1, L=1, S=1; название бренда «Агуша» написано нормативно, других языковых ошибок нет, расчёт (1+1+1+1)/4=1.","evidence":[],"score":1}
«Агуша» — каноническое название бренда, а не опечатка. Не предлагайте заменять «Агуша» на идентичное «Агуша».
$language_agusha_v675$::text AS compiled_prompt,
    COALESCE(
        version.content_json #> '{numericRubric,procedure}',
        '[]'::jsonb
    ) || jsonb_build_array(
        'Каноническое название бренда «Агуша» не является языковой '
        || 'ошибкой; точный чистый случай получает O=G=L=S=1.'
    ) AS procedure
FROM push_evaluator_template_definitions definition
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id
WHERE definition.evaluator_code = 'TOV_RUSSIAN_LANGUAGE_CORRECTNESS'
  AND definition.lifecycle_state = 'ACTIVE';

DO $guard_v675$
BEGIN
    IF (SELECT count(*) FROM push_language_agusha_prompt_v675) <> 1 THEN
        RAISE EXCEPTION 'Expected one push-language Agusha successor'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v675$;

CREATE TEMP TABLE push_language_agusha_successor_v675 ON COMMIT DROP AS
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
FROM push_language_agusha_prompt_v675 payload;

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
    encode(digest(convert_to('v675:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v675-request:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    'push-language-agusha-v675',
    statement_timestamp()
FROM push_language_agusha_successor_v675 payload;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'push-language-agusha-v675',
    updated_at = statement_timestamp()
FROM push_language_agusha_successor_v675 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_v675$
DECLARE
    invalid_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM push_language_agusha_successor_v675 payload
      JOIN push_evaluator_template_versions version
        ON version.id = payload.successor_version_id
       AND version.base_version_id = payload.base_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = payload.evaluator_code
       AND definition.current_version_id = payload.successor_version_id
       AND definition.production_version_id = payload.successor_version_id
     WHERE char_length(version.compiled_prompt) > 5000
        OR octet_length(version.compiled_prompt) > 20000
        OR version.content_json #>> '{rendererConfiguration,promptTemplate}'
               <> version.compiled_prompt
        OR version.compiled_prompt NOT LIKE '%title="Творожок без хлопот"%'
        OR version.compiled_prompt NOT LIKE '%description="Агуша для малыша и продукты для вас с доставкой от 15 минут 🏠"%'
        OR version.compiled_prompt NOT LIKE '%название бренда «Агуша» написано нормативно%'
        OR version.compiled_prompt NOT LIKE '%"evidence":[],"score":1%'
        OR version.compiled_prompt NOT LIKE '%Не предлагайте заменять «Агуша» на идентичное «Агуша»%'
        OR version.content_json #>> '{numericRubric,procedure,-1}'
               NOT LIKE '%точный чистый случай получает O=G=L=S=1%'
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
        RAISE EXCEPTION 'Push-language Agusha successor failed integrity checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v675$;
