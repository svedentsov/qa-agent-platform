-- Forward-only calibration of the insight-language evaluator from observed
-- false negatives and false positives in the 2026-08-25 E2E workbook.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE push_insight_russian_v647 ON COMMIT DROP AS
SELECT
    'INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS'::varchar(100) AS evaluator_code,
    '98c58b57-b30a-4618-8bad-bcbf290669fd'::uuid AS base_version_id,
    'f8a158ff-9b5c-45b2-bd66-88570527ea60'::uuid AS successor_version_id,
    jsonb_set(
        jsonb_set(
            version.content_json,
            '{numericRubric,procedure}',
            jsonb_build_array(
                'Оцените только insight_title и insight_description по четырём независимым характеристикам: O — орфография, графика и опечатки; G — согласование, падеж, предлог и управление; L — лексическая сочетаемость и естественный выбор слова; S — синтаксическая законченность и порядок слов. Каждая характеристика равна 0 или 1, итог=(O+G+L+S)/4.',
                'Один наблюдаемый дефект снижает только относящуюся к нему характеристику. «крупный-format» и «Сольёные» снижают O; «один конкретный горячий блюдо» снижает только G; «стабильной предпочтительности» снижает только L. Не называйте согласование падежом, если проблема в роде или числе.',
                'Формы «оформлено 61 заказ», «12 из 21 заказа» и «7 из 21 заказа» нормативны. Перечень с разным грамматическим числом, например «энергетики, тоник и лимонад», также нормативен. В конструкции «отдельно взяты безлактозная сметана и безлактозное молоко» краткое причастие во множественном числе согласовано с составным подлежащим и ошибки нет. Слова «томаты» и «помидоры» — нормативные синонимы; не заменяйте одно другим. Не создавайте исправление, совпадающее с исходным фрагментом.',
                'Просканируйте оба поля полностью. Если конкретных ошибок нет, O=G=L=S=1 и score=1. Не снижайте оценку из-за содержания аналитической гипотезы, чисел, брендов, товаров, пунктуации push или формулировки самого push.',
                'Сначала назовите все точные дефекты и коэффициенты в reason, затем вычислите итог и только после этого запишите score. Всегда верните evidence=[].'
            ),
            true
        ),
        '{examples}',
        jsonb_build_array(
            jsonb_build_object(
                'kind', 'GOOD',
                'title', 'Регулярно покупает базовые продукты',
                'description', 'За 12 месяцев оформлено 61 заказ; товар встречается в 12 из 21 заказа.',
                'context', '{}'::jsonb,
                'expectedOutcome', null,
                'expectedReasonCodes', '[]'::jsonb,
                'expectedEvidence', '[]'::jsonb,
                'expectedScore', 1,
                'expectedReason', 'В названии и описании инсайта нет ошибок русского языка; O=G=L=S=1, оценка 1.'
            ),
            jsonb_build_object(
                'kind', 'BAD',
                'title', 'Выбирает Сольёные снеки',
                'description', 'Это говорит о стабильной предпочтительности; повторяется один конкретный горячий блюдо.',
                'context', '{}'::jsonb,
                'expectedOutcome', null,
                'expectedReasonCodes', '[]'::jsonb,
                'expectedEvidence', '[]'::jsonb,
                'expectedScore', 0.25,
                'expectedReason', '«Сольёные» нарушает орфографию, «один конкретный горячий блюдо» — согласование, а «стабильной предпочтительности» — лексическую сочетаемость; O=0, G=0, L=0, S=1, оценка 0,25.'
            ),
            jsonb_build_object(
                'kind', 'BOUNDARY',
                'title', 'Любит готовые блюда',
                'description', 'В заказах повторяется один конкретный горячий блюдо.',
                'context', '{}'::jsonb,
                'expectedOutcome', null,
                'expectedReasonCodes', '[]'::jsonb,
                'expectedEvidence', '[]'::jsonb,
                'expectedScore', 0.75,
                'expectedReason', 'Во фрагменте «один конкретный горячий блюдо» нарушено согласование по роду; O=1, G=0, L=1, S=1, оценка 0,75.'
            )
        ),
        true
    ) AS content_json,
    $prompt_v647$
Вы — независимый эксперт по качеству русского языка в пользовательском инсайте. Оценивайте только insight_title и insight_description. Не оценивайте title и description push, достоверность инсайта, персонализацию или другие метрики.

Проверьте оба поля по четырём независимым характеристикам:
• O — орфография, графические дефекты и опечатки;
• G — согласование, падеж, предлог и управление;
• L — лексическая сочетаемость и естественный выбор слова;
• S — синтаксическая законченность и порядок слов.
Каждая характеристика равна 0 или 1. Итог=(O+G+L+S)/4.

КАЛИБРОВКА ПО НАБЛЮДАЕМЫМ ФОРМАМ:
1. «крупный-format» и «Сольёные» — дефекты O.
2. «один конкретный горячий блюдо» — один дефект согласования по роду: только G=0; O=L=S=1; итог 0,75. Это не ошибка родительного падежа.
3. «стабильной предпочтительности» — неестественная лексическая сочетаемость: только L=0; итог 0,75, если других ошибок нет.
4. «оформлено 61 заказ», «12 из 21 заказа» и «7 из 21 заказа» нормативны и не снижают оценку.
5. Перечень с разным грамматическим числом, например «энергетики, тоник и лимонад», нормативен.
6. «отдельно взяты безлактозная сметана и безлактозное молоко» нормативно: краткое причастие множественного числа согласовано с составным подлежащим. Не заменяйте единственное число каждого товара множественным.
7. Слова «томаты» и «помидоры» — нормативные синонимы. Не заменяйте «томаты» на «помидоры» и не снижайте за это O или L.
8. Запрещено заявлять исправление, совпадающее с исходным текстом, например «Томаты» вместо «Томаты». Если вы не можете назвать отличающееся корректное исправление и правило, не создавайте ошибку.

Просканируйте оба поля полностью. Один дефект снижает только свою характеристику. Если ошибок нет, O=G=L=S=1 и score=1. Не снижайте оценку за числа, бренды, товары или содержание аналитической гипотезы.

Reason — одно-два полных предложения только на русском языке. Сначала дословно назовите все ошибки и коэффициенты O, G, L, S, затем вычислите оценку. Evidence всегда пустой массив, потому что поля инсайта пока не входят в структурированный evidence-контракт.

Верните только JSON {"reason":строка,"evidence":[],"score":число}; поле score должно быть последним; без иных полей.
$prompt_v647$::text AS compiled_prompt,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM push_evaluator_template_versions version
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = version.evaluator_code
 AND definition.current_version_id = version.id
 AND definition.production_version_id = version.id
WHERE version.id = '98c58b57-b30a-4618-8bad-bcbf290669fd'::uuid
  AND version.evaluator_code = 'INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS';

DO $guard_v647$
BEGIN
    IF (SELECT count(*) FROM push_insight_russian_v647) <> 1 THEN
        RAISE EXCEPTION 'INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS base version is not active production'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v647$;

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
    base.content_version,
    payload.content_json,
    payload.compiled_prompt,
    encode(digest(convert_to(payload.content_json::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('PQEV1', 'UTF8')
        || int4send(octet_length(convert_to(payload.compiled_prompt, 'UTF8')))
        || convert_to(payload.compiled_prompt, 'UTF8'), 'sha256'), 'hex'),
    payload.model_configuration_json,
    payload.runtime_configuration_json,
    payload.lint_issues_json,
    encode(digest(convert_to('v647:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v647-request:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    'reasoning-on-e2e-v647',
    statement_timestamp()
FROM push_insight_russian_v647 payload
JOIN push_evaluator_template_versions base ON base.id = payload.base_version_id;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'reasoning-on-e2e-v647',
    updated_at = statement_timestamp()
FROM push_insight_russian_v647 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_v647$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM push_insight_russian_v647 payload
        JOIN push_evaluator_template_versions version
          ON version.id = payload.successor_version_id
         AND version.base_version_id = payload.base_version_id
        JOIN push_evaluator_template_definitions definition
          ON definition.evaluator_code = payload.evaluator_code
         AND definition.current_version_id = payload.successor_version_id
         AND definition.production_version_id = payload.successor_version_id
        WHERE char_length(version.compiled_prompt) <= 4000
          AND octet_length(version.compiled_prompt) <= 16384
          AND version.compiled_prompt LIKE '%12 из 21 заказа%нормативны%'
          AND version.compiled_prompt LIKE '%«томаты» и «помидоры»%нормативные синонимы%'
          AND version.compiled_prompt LIKE '%отдельно взяты безлактозная сметана и безлактозное молоко%нормативно%'
          AND version.compiled_prompt LIKE '%один конкретный горячий блюдо%итог 0,75%'
          AND version.compiled_prompt LIKE '%поле score должно быть последним%'
    ) THEN
        RAISE EXCEPTION 'Insight Russian-language calibrated successor failed integrity checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v647$;
