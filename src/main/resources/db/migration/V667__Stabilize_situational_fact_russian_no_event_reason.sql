-- The profile-v7 full E2E audit exposed one unrecovered invalid output in
-- TOV_SITUATIONAL_FACT_GROUNDING. For a product-only message without an
-- external event the model twice returned a technical "score=1" reason.
-- Publish an immutable successor that pins the Russian no-event response.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE push_situational_fact_prompt_v667 ON COMMIT DROP AS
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
    $situational_fact_v667$
Вы — независимый эксперт по метрике «Проверка ситуативного факта». Оценивайте только явные внешние события в title и description текущего push-сообщения.

РАЗРЕШЁННЫЕ ДАННЫЕ:
• только title и description;
• не используйте скрытые факты кампании, профиль получателя, insight, локаль, платформу, провайдера, каталог товаров или внешние знания.

СТРОГИЙ ПОРЯДОК:
1. Дословно выпишите только утверждения о внешнем событии: конкретной календарной дате как событии, погоде, открытии или закрытии объекта, возвращении после отсутствия, состоявшейся либо будущей публичной новости.
2. Срок акции, товарный оффер, ассортимент, наличие, доставка и слова «сегодня», «завтра», «утром», «вечером» внутри бытового сценария не являются внешними событиями.
3. Если список внешних событий пуст, не придумывайте объяснение и верните ДОСЛОВНО: {"reason":"Внешних событий нет; критерий выполнен.","evidence":[],"score":1}
4. Если события есть, явно утверждаемое событие без подтверждения в разрешённых данных получает коэффициент 0. Осторожная гипотеза с явным маркером «возможно», «может быть», «ожидается» получает 0,5. Итог равен среднему коэффициентов.
5. При score<1 evidence содержит только точные цитаты событий из title или description.

ОБЯЗАТЕЛЬНАЯ КАЛИБРОВКА ПУСТОГО СЛУЧАЯ:
• title="Восточное настроение 🍜", description="Готовые азиатские блюда: лапша, вок, роллы, суши" → дословная русская формула пустого случая и score=1;
• title="Сегодня не варим", description="Привезём супы, салаты и закуски" → дословная русская формула пустого случая и score=1;
• title="Сезон открыт", description="Выбирайте сезонные продукты в приложении" → дословная русская формула пустого случая и score=1: метафорический товарный оффер не сообщает о внешнем событии.

КАЛИБРОВКА СОБЫТИЙ:
• «Сегодня открыли новый даркстор» → score=0: явно утверждается неподтверждённое открытие;
• «Возможно, завтра откроется новый даркстор» → score=0,5: событие сформулировано как осторожная гипотеза.

ТРЕБОВАНИЯ К ОТВЕТУ:
• reason должен быть содержательным русским предложением минимум из двух слов;
• технические формулы «score=1», «score 1» и объяснение одним числом запрещены;
• для непустого списка назовите каждое событие, его коэффициент и расчёт;
• перед ответом сверьте числовой расчёт с полем score.

Верните только JSON {"reason":строка,"evidence":массив,"score":число}; score — последнее поле.
$situational_fact_v667$::text,
    jsonb_build_array(
        'Сначала найдите дословные утверждения только о внешних событиях.',
        'Товарный оффер, ассортимент и бытовой сценарий не являются внешним событием.',
        'Для пустого списка используйте только закреплённую русскую формулу без перефразирования.',
        'Для непустого списка назначьте коэффициенты и вычислите их среднее.',
        'Reason должен быть содержательным русским предложением и не может состоять из технической формулы.',
        'Evidence содержит точные цитаты событий, а numeric score является последним полем ответа.'
    )
)) AS seed(compiled_prompt, procedure)
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = 'TOV_SITUATIONAL_FACT_GROUNDING'
 AND definition.lifecycle_state = 'ACTIVE'
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id;

DO $guard_v667$
BEGIN
    IF (SELECT count(*) FROM push_situational_fact_prompt_v667) <> 1 THEN
        RAISE EXCEPTION 'Expected one situational-fact successor'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v667$;

CREATE TEMP TABLE push_situational_fact_successor_v667 ON COMMIT DROP AS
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
FROM push_situational_fact_prompt_v667 payload;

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
    encode(digest(convert_to('v667:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v667-request:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    'situational-fact-russian-no-event-v667',
    statement_timestamp()
FROM push_situational_fact_successor_v667 payload;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'situational-fact-russian-no-event-v667',
    updated_at = statement_timestamp()
FROM push_situational_fact_successor_v667 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_v667$
DECLARE
    invalid_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM push_situational_fact_successor_v667 payload
      JOIN push_evaluator_template_versions version
        ON version.id = payload.successor_version_id
       AND version.base_version_id = payload.base_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = payload.evaluator_code
       AND definition.current_version_id = payload.successor_version_id
       AND definition.production_version_id = payload.successor_version_id
     WHERE char_length(version.compiled_prompt) > 4000
        OR octet_length(version.compiled_prompt) > 16384
        OR version.compiled_prompt NOT LIKE '%Внешних событий нет; критерий выполнен.%'
        OR version.compiled_prompt NOT LIKE '%Восточное настроение 🍜%'
        OR version.compiled_prompt NOT LIKE '%Сезон открыт%'
        OR version.compiled_prompt NOT LIKE '%технические формулы «score=1»%'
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
                    'LOCALE', 'CAMPAIGN_TYPE', 'PLATFORM',
                    'PROVIDER_PROFILE', 'CAMPAIGN_CONTEXT'
                )
           );

    IF invalid_count <> 0 THEN
        RAISE EXCEPTION 'Situational-fact successor failed integrity checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v667$;
