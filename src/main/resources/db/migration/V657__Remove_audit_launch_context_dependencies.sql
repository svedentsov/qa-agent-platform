-- The audit launch contract no longer accepts campaign type, locale, platform
-- or provider. Publish immutable successors for every active evaluator so a
-- newly published profile cannot retain those inputs through an old binding.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE push_context_free_evaluators_v657 ON COMMIT DROP AS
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
), cleaned AS (
    SELECT
        active.*,
        jsonb_set(
            active.runtime_configuration_json,
            '{inputs}',
            COALESCE(
                (
                    SELECT jsonb_agg(input.value ORDER BY input.ordinality)
                    FROM jsonb_array_elements(
                        COALESCE(active.runtime_configuration_json->'inputs', '[]'::jsonb)
                    ) WITH ORDINALITY AS input(value, ordinality)
                    WHERE input.value->>'source' NOT IN ('LOCALE', 'CAMPAIGN_TYPE')
                ),
                '[]'::jsonb
            ),
            true
        ) AS clean_runtime_configuration_json,
        CASE active.evaluator_code
            WHEN 'INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS' THEN
                jsonb_set(
                    active.content_json,
                    '{numericRubric,allowedInputs}',
                    '["insight_title и insight_description; title и description push не оцениваются"]'::jsonb,
                    true
                )
            WHEN 'INSIGHT_TITLE_DESCRIPTION_ALIGNMENT' THEN
                jsonb_set(
                    jsonb_set(
                        active.content_json,
                        '{numericRubric,allowedInputs}',
                        '["insight_title и insight_description; поля push не передаются и не оцениваются"]'::jsonb,
                        true
                    ),
                    '{requiredContext}',
                    '["Только insight_title и insight_description."]'::jsonb,
                    true
                )
            WHEN 'TOV_PERSONALIZATION_CONFIDENCE' THEN
                jsonb_set(
                    jsonb_set(
                        active.content_json,
                        '{numericRubric,allowedInputs}',
                        '["title", "description", "insight_title", "insight_description"]'::jsonb,
                        true
                    ),
                    '{requiredContext}',
                    '["Только title, description, insight_title и insight_description."]'::jsonb,
                    true
                )
            WHEN 'TOV_PERSONALIZATION_GROUNDING' THEN
                jsonb_set(
                    jsonb_set(
                        active.content_json,
                        '{numericRubric,allowedInputs}',
                        '["title", "description", "insight_title", "insight_description"]'::jsonb,
                        true
                    ),
                    '{requiredContext}',
                    '["Только title, description, insight_title и insight_description."]'::jsonb,
                    true
                )
            WHEN 'TOV_SENSITIVE_INFERENCE_DISCLOSURE' THEN
                jsonb_set(
                    jsonb_set(
                        active.content_json,
                        '{numericRubric,allowedInputs}',
                        '["title", "description", "insight_title", "insight_description"]'::jsonb,
                        true
                    ),
                    '{requiredContext}',
                    '["Только title, description, insight_title и insight_description."]'::jsonb,
                    true
                )
            WHEN 'TOV_EXCLAMATION' THEN
                jsonb_set(
                    jsonb_set(
                        jsonb_set(
                            jsonb_set(
                                active.content_json,
                                '{objective}',
                                to_jsonb('Проверяет каждый восклицательный знак: он допустим, когда в том же поле явно названа новинка, долгожданный запуск или погодный акцент.'::text),
                                true
                            ),
                            '{numericRubric,metricDefinition}',
                            to_jsonb('Проверяет долю восклицательных знаков, поддержанных наблюдаемой формулировкой о новинке, долгожданном запуске или погодном акценте в том же поле.'::text),
                            true
                        ),
                        '{numericRubric,allowedInputs}',
                        '["title", "description"]'::jsonb,
                        true
                    ),
                    '{requiredContext}',
                    '["Дополнительный context не требуется; скрытые параметры запуска не используются."]'::jsonb,
                    true
                )
            ELSE active.content_json
        END AS clean_content_json,
        CASE active.evaluator_code
            WHEN 'TOV_PERSONALIZATION_CONFIDENCE' THEN replace(
                active.compiled_prompt,
                'Разрешённые входы: title, description, insight_title, insight_description, locale и optional campaign_type.',
                'Разрешённые входы: title, description, insight_title и insight_description.'
            )
            WHEN 'TOV_PERSONALIZATION_GROUNDING' THEN replace(
                active.compiled_prompt,
                'Разрешённые входы: title, description, insight_title, insight_description, locale и optional campaign_type.',
                'Разрешённые входы: title, description, insight_title и insight_description.'
            )
            WHEN 'TOV_SENSITIVE_INFERENCE_DISCLOSURE' THEN replace(
                active.compiled_prompt,
                'Разрешённые входы: title, description, insight_title, insight_description, locale и optional campaign_type.',
                'Разрешённые входы: title, description, insight_title и insight_description.'
            )
            WHEN 'TOV_EXCLAMATION' THEN replace(
                replace(
                    replace(
                        replace(
                            active.compiled_prompt,
                            'TOV_EXCLAMATION · Проверяет каждый восклицательный знак: он допустим только для подтверждённой долгожданной новинки или уместного погодного акцента; сообщение о скидке само по себе не является исключением.',
                            'TOV_EXCLAMATION · Проверяет каждый восклицательный знак: он допустим, когда в том же поле явно названа новинка, долгожданный запуск или погодный акцент.'
                        ),
                        '•title, description и только объявленные reference/context inputs',
                        '•title и description'
                    ),
                    '•Учитываются только exact опубликованные исключения.',
                    '•Скрытые параметры запуска и справочные исключения не используются.'
                ),
                '•Используйте только exact опубликованные справочные записи, переданные платформой.',
                '•Разрешайте знак только по наблюдаемым словам в том же поле: новинка, долгожданный запуск либо погодный акцент.'
            )
            ELSE active.compiled_prompt
        END AS clean_compiled_prompt
    FROM active_versions active
)
SELECT * FROM cleaned;

DO $guard_v657$
DECLARE
    active_count integer;
BEGIN
    SELECT count(*) INTO active_count
      FROM push_evaluator_template_definitions
     WHERE lifecycle_state = 'ACTIVE'
       AND current_version_id = production_version_id;

    IF active_count = 0
       OR (SELECT count(*) FROM push_context_free_evaluators_v657) <> active_count THEN
        RAISE EXCEPTION 'Expected one context-free successor for every active production evaluator'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v657$;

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
    encode(digest(convert_to(payload.clean_content_json::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('PQEV1', 'UTF8')
        || int4send(octet_length(convert_to(payload.clean_compiled_prompt, 'UTF8')))
        || convert_to(payload.clean_compiled_prompt, 'UTF8'), 'sha256'), 'hex'),
    payload.model_configuration_json,
    payload.clean_runtime_configuration_json,
    payload.lint_issues_json,
    encode(digest(convert_to(
        'v657:' || payload.successor_version_id::text,
        'UTF8'
    ), 'sha256'), 'hex'),
    encode(digest(convert_to(
        'v657-request:' || payload.successor_version_id::text,
        'UTF8'
    ), 'sha256'), 'hex'),
    'remove-audit-launch-context-v657',
    statement_timestamp()
FROM push_context_free_evaluators_v657 payload;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'remove-audit-launch-context-v657',
    updated_at = statement_timestamp()
FROM push_context_free_evaluators_v657 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_v657$
DECLARE
    invalid_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM push_context_free_evaluators_v657 payload
      JOIN push_evaluator_template_versions version
        ON version.id = payload.successor_version_id
       AND version.base_version_id = payload.base_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = payload.evaluator_code
       AND definition.current_version_id = payload.successor_version_id
       AND definition.production_version_id = payload.successor_version_id
     WHERE EXISTS (
               SELECT 1
                 FROM jsonb_array_elements(
                     COALESCE(version.runtime_configuration_json->'inputs', '[]'::jsonb)
                 ) input
                WHERE input->>'source' IN ('LOCALE', 'CAMPAIGN_TYPE')
           )
        OR lower(version.compiled_prompt) ~ '(locale|campaign_type)'
        OR lower(version.content_json::text) ~ '(locale|campaign_type|тип кампании)';

    IF invalid_count <> 0 THEN
        RAISE EXCEPTION 'Context-free evaluator successors failed integrity checks: %', invalid_count
            USING ERRCODE = '23514';
    END IF;
END
$verify_v657$;
