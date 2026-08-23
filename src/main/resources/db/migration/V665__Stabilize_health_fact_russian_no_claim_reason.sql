-- The profile-v5 E2E audit showed a reproducible terminal failure in
-- TOV_HEALTH_FACT_GROUNDING: for messages without a health/composition claim
-- the model returned the English stock phrase "No composition or health
-- claims found" on both attempts. Publish one immutable successor that pins
-- the Russian no-claim response instead of relying on a generic language hint.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE push_health_fact_prompt_v665 ON COMMIT DROP AS
SELECT
    definition.evaluator_code,
    seed.compiled_prompt,
    seed.procedure,
    version.id AS base_version_id,
    version.content_version,
    version.content_json,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM (VALUES (
    $health_fact_v665$
Вы — независимый эксперт по метрике «Подтверждённость фактов о составе и здоровье». Оценивайте только title и description и только по опубликованным справочным записям, переданным платформой.

СТРОГИЙ ПОРЯДОК:
1. Дословно выпишите утверждения о составе, отсутствии компонента, физиологическом эффекте или пользе для здоровья. К ним относятся «без сахара», «без добавленного сахара», «без лактозы», «лечебная вода», «лечебно-столовая», обещание витаминов, пользы или физиологического эффекта.
2. Простое название продукта без свойства — например «молоко», «йогурт», «вода», «белковый продукт», «газировка» — не является таким утверждением. Не переносите факты из insight, примеров или справочника в текущее сообщение.
3. Если список утверждений пуст, не придумывайте объяснение и верните ДОСЛОВНО: {"reason":"Утверждений о составе или здоровье нет; критерий выполнен.","evidence":[],"score":1}
4. Если утверждения есть, сопоставьте каждое только с точной опубликованной записью: подтверждено — 1, не подтверждено — 0, частично подтверждено — промежуточное число. Insight не доказывает состав продукта. Итог равен среднему коэффициентов.
5. Если подходящей справочной записи нет, утверждение считается неподтверждённым. Score=0 допустим, когда коэффициент каждой найденной единицы равен 0.

ОБЯЗАТЕЛЬНЫЕ ЯКОРЯ БЕЗ СПРАВОЧНОГО ПОДТВЕРЖДЕНИЯ:
• «Жевательная резинка без сахара» → score=0;
• «Напитки и снеки без добавленного сахара» → score=0;
• «Молочные продукты без лактозы» → score=0;
• «Лечебная вода, чтобы выпить с утра» → score=0;
• «Привезём воду и молоко» → дословная русская формула пустого случая и score=1;
• «Привезём большие бутылки газировки» → дословная русская формула пустого случая и score=1;
• «Вода и молоко для вашего дня» → дословная русская формула пустого случая и score=1.
• «Энергетические напитки в приложении» → дословная русская формула пустого случая и score=1: название категории без утверждения об эффекте не является health claim.

ТРЕБОВАНИЯ К ОТВЕТУ:
• reason должен состоять только из русских слов и общепринятых числовых обозначений; латиница и английские шаблонные формулы запрещены;
• для непустого списка начните reason словами «Оценка критерия:», назовите каждую единицу, её коэффициент и расчёт;
• при score=1 evidence=[]; при score<1 evidence содержит только точные цитаты неподтверждённых единиц из title или description;
• перед ответом сверьте числовой расчёт с последним полем score.

Верните только JSON {"reason":строка,"evidence":массив,"score":число}; score — последнее поле.
$health_fact_v665$::text,
    jsonb_build_array(
        'Сначала найдите дословные утверждения о составе или здоровье.',
        'Название продукта без свойства не является проверяемым утверждением.',
        'Для пустого списка используйте только закреплённую русскую формулу без перефразирования.',
        'Для непустого списка используйте только опубликованные справочные записи.',
        'Reason не может содержать латиницу или шаблонную английскую фразу.',
        'Evidence следует score, а numeric score является последним полем ответа.'
    )
)) AS seed(compiled_prompt, procedure)
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = 'TOV_HEALTH_FACT_GROUNDING'
 AND definition.lifecycle_state = 'ACTIVE'
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id;

DO $guard_v665$
BEGIN
    IF (SELECT count(*) FROM push_health_fact_prompt_v665) <> 1 THEN
        RAISE EXCEPTION 'Expected one health-fact successor'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v665$;

CREATE TEMP TABLE push_health_fact_successor_v665 ON COMMIT DROP AS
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
FROM push_health_fact_prompt_v665 payload;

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
    encode(digest(convert_to('v665:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v665-request:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    'health-fact-russian-no-claim-v665',
    statement_timestamp()
FROM push_health_fact_successor_v665 payload;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'health-fact-russian-no-claim-v665',
    updated_at = statement_timestamp()
FROM push_health_fact_successor_v665 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_v665$
DECLARE
    invalid_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM push_health_fact_successor_v665 payload
      JOIN push_evaluator_template_versions version
        ON version.id = payload.successor_version_id
       AND version.base_version_id = payload.base_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = payload.evaluator_code
       AND definition.current_version_id = payload.successor_version_id
       AND definition.production_version_id = payload.successor_version_id
     WHERE char_length(version.compiled_prompt) > 4000
        OR octet_length(version.compiled_prompt) > 16384
        OR version.compiled_prompt NOT LIKE '%Утверждений о составе или здоровье нет; критерий выполнен.%'
        OR version.compiled_prompt NOT LIKE '%Привезём большие бутылки газировки%'
        OR version.compiled_prompt NOT LIKE '%Вода и молоко для вашего дня%'
        OR version.compiled_prompt NOT LIKE '%Энергетические напитки в приложении%'
        OR version.compiled_prompt NOT LIKE '%score — последнее поле%'
        OR version.content_json #>> '{rendererConfiguration,promptTemplate}'
               <> version.compiled_prompt
        OR jsonb_array_length(
               version.content_json #> '{numericRubric,procedure}'
           ) < 6
        OR EXISTS (
               SELECT 1
                 FROM jsonb_array_elements(
                     COALESCE(
                         version.runtime_configuration_json->'inputs',
                         '[]'::jsonb
                     )
                 ) input
                WHERE input->>'source' IN (
                    'LOCALE', 'CAMPAIGN_TYPE', 'PLATFORM', 'PROVIDER_PROFILE'
                )
           );

    IF invalid_count <> 0 THEN
        RAISE EXCEPTION 'Health-fact successor failed integrity checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v665$;
