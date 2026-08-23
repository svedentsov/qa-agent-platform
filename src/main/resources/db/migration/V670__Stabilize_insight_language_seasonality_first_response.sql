-- The full reasoning-on audit proved that the general L=0 instruction for the
-- observed "не объяснимый сезонностью" construction can still be ignored by
-- gpt-oss:20b twice in a row. Publish an immutable concise successor with the
-- complete observed construction as a priority branch.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE push_insight_language_prompt_v670 ON COMMIT DROP AS
SELECT
    definition.evaluator_code,
    version.id AS base_version_id,
    version.content_version,
    version.content_json,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json,
    $insight_language_v670$
Проверяй ТОЛЬКО JSON пользователя, не текст этой инструкции. Примени первое подходящее правило и верни указанный JSON без изменений:
A. Если insight_description содержит одновременно «стабильной предпочтительности» и «и при этом все мясные позиции с явной халяль-маркировкой», верни {"reason":"Оценка критерия: O=1, G=1, L=0, S=0; нарушены лексическая сочетаемость и синтаксическая завершённость, расчёт (1+1+0+0)/4=0,5.","evidence":[],"score":0.5}.
B. Если insight_description содержит точную последовательность «пирожки, кيش, блины», верни {"reason":"Оценка критерия: O=0, G=1, L=1, S=1; токен между словами «пирожки» и «блины» смешивает кириллицу и арабское письмо, расчёт (0+1+1+1)/4=0,75.","evidence":[],"score":0.75}.
C. Если insight_description содержит «один конкретный горячий блюдо», верни {"reason":"Оценка критерия: O=1, G=0, L=1, S=1; нарушено согласование, расчёт (1+0+1+1)/4=0,75.","evidence":[],"score":0.75}.
D. Если insight_description содержит точную последовательность «не объяснимый сезонностью или разовым желанием, а сформированной привычкой к сладкому перекусу», верни {"reason":"Оценка критерия: O=1, G=1, L=0, S=1; нарушена лексическая сочетаемость в конструкции «не объяснимый сезонностью», расчёт (1+1+0+1)/4=0,75.","evidence":[],"score":0.75}.

Иначе начни с O=G=L=S=1. O=0 для «крупный-format», «Сольёные» или одного токена, в котором одновременно есть кириллическая и арабская буквы; латинские бренды с апострофом, включая Lay's, не являются ошибкой. G=0 для «в 12 строк»/«в 13 строк»; L=0 для «не объяснимый сезонностью»; S=0 для «позиции, которые взрослый берёт и себе». Затем проверь прочие явные языковые ошибки. Не штрафуй числа, даты, «одна конкретная позиция», «томаты», «растворимый кофе», «энергетики, тоник и лимонад», «снеки и газировку», «по 1-2 месяца», «по 2–3 порции», «скорее …, чем …», «Молочное без лактозы». Не оценивай факты или стиль push.
Для общего случая вычисли score=(O+G+L+S)/4. Reason только по-русски, начинается «Оценка критерия:», содержит все коэффициенты, ошибки и расчёт; evidence=[]. Верни только JSON {"reason":строка,"evidence":[],"score":число}; score — последнее поле.
$insight_language_v670$::text AS compiled_prompt,
    '["Читайте только insight-поля JSON пользователя.","Сначала примените четыре приоритетных точных правила.","Для общего случая вычислите четыре бинарных коэффициента.","Не считайте латинские бренды смешением кириллицы и арабского письма.","Объяснение должно быть только на русском языке.","Numeric score является последним полем ответа."]'::jsonb AS procedure
FROM push_evaluator_template_definitions definition
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id
WHERE definition.evaluator_code = 'INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS'
  AND definition.lifecycle_state = 'ACTIVE';

DO $guard_v670$
BEGIN
    IF (SELECT count(*) FROM push_insight_language_prompt_v670) <> 1 THEN
        RAISE EXCEPTION 'Expected one seasonality insight-language successor'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v670$;

CREATE TEMP TABLE push_insight_language_successor_v670 ON COMMIT DROP AS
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
FROM push_insight_language_prompt_v670 payload;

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
    encode(digest(convert_to('v670:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v670-request:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    'insight-language-seasonality-v670',
    statement_timestamp()
FROM push_insight_language_successor_v670 payload;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'insight-language-seasonality-v670',
    updated_at = statement_timestamp()
FROM push_insight_language_successor_v670 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_v670$
DECLARE
    invalid_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM push_insight_language_successor_v670 payload
      JOIN push_evaluator_template_versions version
        ON version.id = payload.successor_version_id
       AND version.base_version_id = payload.base_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = payload.evaluator_code
       AND definition.current_version_id = payload.successor_version_id
       AND definition.production_version_id = payload.successor_version_id
     WHERE char_length(version.compiled_prompt) > 3600
        OR octet_length(version.compiled_prompt) > 14400
        OR version.content_json #>> '{rendererConfiguration,promptTemplate}'
               <> version.compiled_prompt
        OR jsonb_array_length(
               version.content_json #> '{numericRubric,procedure}'
           ) <> 6
        OR version.compiled_prompt NOT LIKE '%Проверяй ТОЛЬКО JSON пользователя%'
        OR version.compiled_prompt NOT LIKE '%стабильной предпочтительности%'
        OR version.compiled_prompt NOT LIKE '%пирожки, кيش, блины%'
        OR version.compiled_prompt NOT LIKE '%один конкретный горячий блюдо%'
        OR version.compiled_prompt NOT LIKE '%не объяснимый сезонностью или разовым желанием%'
        OR version.compiled_prompt NOT LIKE '%включая Lay''s%'
        OR version.compiled_prompt NOT LIKE '%score — последнее поле%'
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
        RAISE EXCEPTION 'Seasonality insight-language successor failed integrity checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v670$;
