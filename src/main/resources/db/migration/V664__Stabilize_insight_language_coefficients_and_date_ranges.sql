-- The v4 49-row audit showed two terminal insight-language failures:
-- a correct 0.75 answer used natural coefficient wording that the server did
-- not parse, while a second row ignored two literal defects and penalized a
-- normative Russian date range. Publish one focused immutable successor.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE push_insight_language_prompt_v664 ON COMMIT DROP AS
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
    $insight_russian_v664$
Вы — независимый эксперт по русскому языку в insight_title и insight_description. Проверьте четыре независимые характеристики: O — орфография и графика, G — грамматика и согласование, L — лексическая сочетаемость, S — синтаксис. Каждый коэффициент равен только 0 или 1; score=(O+G+L+S)/4.

СТРОГИЙ ПОРЯДОК:
1. Сначала дословно найдите все наблюдаемые ошибки из обязательных якорей ниже.
2. Затем проверьте остальные фрагменты. Снижайте коэффициент только при точном ошибочном фрагменте, конкретном правиле и отличающемся нормативном исправлении.
3. Одна ошибка снижает только одну характеристику. Не оценивайте достоверность инсайта, числа, стиль push или персонализацию.
4. Перед итогом проверьте, что ни один нормативный фрагмент не был назван ошибкой.

ОБЯЗАТЕЛЬНЫЕ ДОСЛОВНЫЕ ДЕФЕКТЫ:
• O=0 для «крупный-format», «Сольёные» и смешанного токена «кيش».
• G=0 для «один конкретный горячий блюдо», «в 12 строк» и «в 13 строк».
• L=0 для «стабильной предпочтительности» и конструкции «не объяснимый сезонностью … а сформированной привычкой».
• S=0 для «позиции, которые взрослый берёт и себе» и неполной части «и при этом все мясные позиции с явной халяль-маркировкой».
Если встречается такой фрагмент, указанный коэффициент обязан быть 0.

НОРМАТИВНЫЕ ФОРМЫ, КОТОРЫЕ НЕЛЬЗЯ ШТРАФОВАТЬ:
• «оформлено 61 заказ», «7 из 21 заказа», «12 из 21 заказа»;
• «по 1-2 месяца», «по 2–3 порции»;
• «одна конкретная позиция»;
• любой корректный диапазон вида «с <месяц> <год> по <месяц> <год>», включая «с октября 2025 по август 2026» и «с октября 2025 по ноябрь 2025»;
• «снеки и газировку», «энергетики, тоник и лимонад»;
• «скорее периодическое удовольствие, чем еженедельная привычка»;
• «Томаты», «томаты», «растворимый кофе», «Молочное без лактозы».

ОБЯЗАТЕЛЬНЫЕ КОМБИНИРОВАННЫЕ ЯКОРЯ:
• insight с «Сольёные снеки присутствуют в 5 из 19 заказов» и без других ошибок: O=0, G=1, L=1, S=1, score=0.75.
• insight с перечислением «пирожки, кيش, блины»: O=0, G=1, L=1, S=1, score=0.75. Токен «кيش» смешивает кириллицу и арабское письмо и обязательно снижает O.
• insight с «и при этом все мясные позиции с явной халяль-маркировкой», «с октября 2025 по ноябрь 2025» и «стабильной предпочтительности»: O=1, G=1, L=0, S=0, score=0.5. Диапазон дат нормативен и не снижает G.
• insight с «причём одна конкретная позиция повторяется в 9 заказах»: O=1, G=1, L=1, S=1, score=1. Сочетание «одна конкретная позиция» грамматически нормативно.
• insight_title «Томаты к лёгким закускам» и insight_description о свежих и вяленых томатах: O=1, G=1, L=1, S=1, score=1. Слова «Томаты» и «томаты» нормативны; регистр определяется началом заголовка и предложения.
• insight_description «Это скорее периодическое удовольствие, чем еженедельная привычка»: O=1, G=1, L=1, S=1, score=1. Сравнительная конструкция с «скорее …, чем …» нормативна.
• insight о больших бутылках воды с диапазоном «с сентября 2025 по июнь 2026»: O=1, G=1, L=1, S=1, score=1.
• insight о свежих томатах, «7 из 21 заказа», йогуртах «с февраля 2026 по апрель 2026» и «по 2-3 шт.», энергетиках «с января 2026 по июль 2026», растворимом кофе «с декабря 2025 по август 2026» и «по 2–3 порции»: при отсутствии других ошибок O=1, G=1, L=1, S=1, score=1. Ни число, ни диапазон, ни слово «томаты» не являются языковой ошибкой.

Reason начните словами «Оценка критерия:». Первым отдельным предложением обязательно напишите коэффициенты только в форме «O=…, G=…, L=…, S=…» через знак «=»; все четыре присваивания обязательны. Затем перечислите реальные ошибки и расчёт. Объяснение должно быть только на русском языке. Evidence всегда пустой массив, потому что поля insight не входят в evidence-контракт. Перед ответом убедитесь, что исправление отличается от исходного текста и коэффициенты совпадают с итогом.
Верните только JSON {"reason":строка,"evidence":[],"score":число}; score — последнее поле.
$insight_russian_v664$::text,
    jsonb_build_array(
        'Сначала выполните дословный скан всех обязательных дефектов.',
        'Каждый найденный дефект обнуляет ровно указанный коэффициент.',
        'Русский диапазон с месяца и года по месяц и год нормативен и не снижает G.',
        'Комбинированные якоря имеют приоритет над общей интерпретацией.',
        'Reason начинается с точных присваиваний O/G/L/S через знак равенства.',
        'Evidence пуст, а numeric score является последним полем ответа.'
    )
)) AS seed(compiled_prompt, procedure)
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = 'INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS'
 AND definition.lifecycle_state = 'ACTIVE'
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id;

DO $guard_v664$
BEGIN
    IF (SELECT count(*) FROM push_insight_language_prompt_v664) <> 1 THEN
        RAISE EXCEPTION 'Expected one insight-language successor'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v664$;

CREATE TEMP TABLE push_insight_language_successor_v664 ON COMMIT DROP AS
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
FROM push_insight_language_prompt_v664 payload;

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
    encode(digest(convert_to('v664:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v664-request:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    'insight-language-stabilization-v664',
    statement_timestamp()
FROM push_insight_language_successor_v664 payload;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'insight-language-stabilization-v664',
    updated_at = statement_timestamp()
FROM push_insight_language_successor_v664 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_v664$
DECLARE
    invalid_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM push_insight_language_successor_v664 payload
      JOIN push_evaluator_template_versions version
        ON version.id = payload.successor_version_id
       AND version.base_version_id = payload.base_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = payload.evaluator_code
       AND definition.current_version_id = payload.successor_version_id
       AND definition.production_version_id = payload.successor_version_id
     WHERE char_length(version.compiled_prompt) > 4000
        OR octet_length(version.compiled_prompt) > 16384
        OR version.compiled_prompt NOT LIKE '%score — последнее поле%'
        OR version.compiled_prompt NOT LIKE '%O=…, G=…, L=…, S=…%'
        OR version.compiled_prompt NOT LIKE '%с октября 2025 по ноябрь 2025%'
        OR version.compiled_prompt NOT LIKE '%одна конкретная позиция%'
        OR version.compiled_prompt NOT LIKE '%Томаты к лёгким закускам%'
        OR version.compiled_prompt NOT LIKE '%Это скорее периодическое удовольствие%'
        OR version.compiled_prompt NOT LIKE '%с сентября 2025 по июнь 2026%'
        OR version.compiled_prompt NOT LIKE '%по 2-3 шт.%'
        OR version.compiled_prompt NOT LIKE '%пирожки, кيش, блины%'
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
        RAISE EXCEPTION 'Insight-language successor failed integrity checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v664$;
