-- The reasoning-on calibration run showed that the model treated a scenario
-- as mandatory for a coherent push and then returned a numeric score that
-- contradicted its own T/C/S/P calculation. Publish a forward-only successor
-- with explicit definitions for product and category announcements.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE push_format_fit_v654 ON COMMIT DROP AS
SELECT
    'TOV_FORMAT_FIT'::varchar(100) AS evaluator_code,
    'd6035a19-c2de-43e3-aaf0-db91a7166534'::uuid AS base_version_id,
    '4f8eed55-0ec3-456f-a995-172c97b32762'::uuid AS successor_version_id,
    jsonb_set(
        jsonb_set(
            version.content_json,
            '{numericRubric,procedure}',
            jsonb_build_array(
                'Рассчитайте T — смысловое единство title и description, C — отсутствие двух независимых условий, S — понятность при быстром просмотре, P — пригодность сообщения для push; каждый коэффициент от 0 до 1, итог=(T+C+S+P)/4.',
                'T=1, если части относятся к одному товару, категории, предложению, потребности, ситуации или совместимому образу. Сценарий, время и настроение достаточны, но не обязательны. Заголовок-категория и перечень товаров этой категории образуют одну тему.',
                'C=1, если нет двух независимых условий, ограничений или требований. Перечень нескольких товаров одной категории не является перечнем условий. S=1 для короткого понятного текста; внешний контекст, акция и подробный сценарий не обязательны.',
                'P=1 для краткого сообщения о товаре, категории, подборке, доставке или доступности. Цена, скидка, промокод и CTA не обязательны. Низкая оценка относится к перегруженному сообщению с несколькими условиями, а не к простому товарному анонсу.',
                'Сначала укажите T, C, S, P и расчёт. Перед ответом проверьте, что число после знака равенства совпадает с последним полем score.'
            ),
            true
        ),
        '{examples}',
        jsonb_build_array(
            jsonb_build_object(
                'kind', 'GOOD',
                'title', 'Готовая еда 🍽️',
                'description', 'Привезём салаты, закуски и десерты',
                'context', '{}'::jsonb,
                'expectedOutcome', null,
                'expectedReasonCodes', '[]'::jsonb,
                'expectedEvidence', '[]'::jsonb,
                'expectedScore', 1,
                'expectedReason', 'Обе части описывают готовую еду; перечень товаров не является перечнем условий, текст короткий и пригоден для push, поэтому T=C=S=P=1 и оценка 1.'
            ),
            jsonb_build_object(
                'kind', 'GOOD',
                'title', 'К готовому блюду',
                'description', 'Доставим овощи к вашему ужину',
                'context', '{}'::jsonb,
                'expectedOutcome', null,
                'expectedReasonCodes', '[]'::jsonb,
                'expectedEvidence', '[]'::jsonb,
                'expectedScore', 1,
                'expectedReason', 'Заголовок и описание объединены темой дополнения к блюду; сообщение короткое, понятное и пригодно для push, поэтому T=C=S=P=1 и оценка 1.'
            ),
            jsonb_build_object(
                'kind', 'BAD',
                'title', 'Большая акция',
                'description', 'Скидки на пять категорий только в выбранных городах, при заказе от 1000 ₽, с промокодом и отдельными условиями доставки.',
                'context', '{}'::jsonb,
                'expectedOutcome', null,
                'expectedReasonCodes', '[]'::jsonb,
                'expectedEvidence', jsonb_build_array(
                    jsonb_build_object(
                        'field', 'description',
                        'exactExcerpt', 'только в выбранных городах, при заказе от 1000 ₽, с промокодом и отдельными условиями доставки'
                    )
                ),
                'expectedScore', 0,
                'expectedReason', 'Сообщение перегружено несколькими независимыми условиями и требует полного формата; оценка 0.'
            )
        ),
        true
    ) AS content_json,
    $prompt_v654$
Вы — независимый эксперт по метрике «Подходящий формат». Оценивайте только четыре свойства title и description:
• T — смысловое единство частей;
• C — отсутствие двух независимых условий, ограничений или требований;
• S — понятность при быстром просмотре;
• P — пригодность сообщения для push.
Каждый коэффициент равен числу от 0 до 1; score=(T+C+S+P)/4.

ТОЧНЫЕ ОПРЕДЕЛЕНИЯ:
1. T=1, если title и description относятся к одному товару, категории, предложению, потребности, ситуации или совместимому образу. Сценарий, время и настроение — достаточный, но не обязательный способ связи. Заголовок-категория и перечень товаров этой категории образуют одну тему.
2. C=1, если нет двух независимых условий, ограничений или требований. Перечень товаров одной категории не является перечнем условий.
3. S=1 для короткого понятного текста. Не требуйте внешнего контекста, акции, цены, CTA или подробного сценария.
4. P=1 для краткого сообщения о товаре, категории, подборке, доставке или доступности. Цена, скидка, промокод и CTA не обязательны.

ОБЯЗАТЕЛЬНЫЕ КАЛИБРОВКИ С T=C=S=P=1 И SCORE=1:
• «Готовая еда 🍽️» + «Привезём салаты, закуски и десерты»;
• «К готовому блюду» + «Доставим овощи к вашему ужину»;
• «Прохладный глоток 🧊» + «Освежаемся газированной минералкой»;
• «Сладкий перекус» + «Собрали творожные глазированные десерты для уютного вечера»;
• «Халяль для вас» + «Халяльное мясо птицы на вашем столе»;
• «Чистый аккорд» + «Жевательная резинка без сахара».

Низкая оценка допустима для реально перегруженного сообщения с несколькими независимыми условиями, ограничениями и деталями, которые требуют информера или сторис. Не оценивайте стилистическую красоту, силу пользовательской пользы или наличие акции.

Сначала полным русским предложением укажите T, C, S, P и расчёт. Перед отправкой убедитесь, что результат расчёта совпадает с полем score. При score=1 evidence=[]; при score<1 приведите точную подстроку, доказывающую перегрузку или несвязность.

Верните только JSON {"reason":строка,"evidence":массив,"score":число}; поле score должно быть последним; без иных полей.
$prompt_v654$::text AS compiled_prompt,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM push_evaluator_template_versions version
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = version.evaluator_code
 AND definition.current_version_id = version.id
 AND definition.production_version_id = version.id
WHERE version.id = 'd6035a19-c2de-43e3-aaf0-db91a7166534'::uuid
  AND version.evaluator_code = 'TOV_FORMAT_FIT';

DO $guard_v654$
BEGIN
    IF (SELECT count(*) FROM push_format_fit_v654) <> 1 THEN
        RAISE EXCEPTION 'TOV_FORMAT_FIT base version is not active production'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v654$;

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
    encode(digest(convert_to('v654:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v654-request:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    'reasoning-on-e2e-v654',
    statement_timestamp()
FROM push_format_fit_v654 payload
JOIN push_evaluator_template_versions base ON base.id = payload.base_version_id;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'reasoning-on-e2e-v654',
    updated_at = statement_timestamp()
FROM push_format_fit_v654 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_v654$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM push_format_fit_v654 payload
        JOIN push_evaluator_template_versions version
          ON version.id = payload.successor_version_id
         AND version.base_version_id = payload.base_version_id
        JOIN push_evaluator_template_definitions definition
          ON definition.evaluator_code = payload.evaluator_code
         AND definition.current_version_id = payload.successor_version_id
         AND definition.production_version_id = payload.successor_version_id
        WHERE char_length(version.compiled_prompt) <= 4000
          AND octet_length(version.compiled_prompt) <= 16384
          AND version.compiled_prompt LIKE '%Готовая еда 🍽️%'
          AND version.compiled_prompt LIKE '%T=C=S=P=1%'
          AND version.compiled_prompt LIKE '%Перечень товаров одной категории не является перечнем условий%'
          AND version.compiled_prompt LIKE '%результат расчёта совпадает с полем score%'
          AND version.compiled_prompt LIKE '%поле score должно быть последним%'
    ) THEN
        RAISE EXCEPTION 'Format-fit calibrated successor failed integrity checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v654$;
