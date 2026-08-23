-- Forward-only calibration after the 2026-08-25 reasoning-on E2E audit.
-- Historical versions and audit snapshots remain immutable.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE push_user_benefit_v646 ON COMMIT DROP AS
SELECT
    'TOV_USER_BENEFIT'::varchar(100) AS evaluator_code,
    '510b61b2-2dac-ef36-8cd5-c6a855126cd3'::uuid AS base_version_id,
    'bbe34870-01c7-462a-a103-ff2cca845351'::uuid AS successor_version_id,
    jsonb_set(
        jsonb_set(
            version.content_json,
            '{numericRubric,procedure}',
            jsonb_build_array(
                'Найдите в title и description все каналы пользы. Один явно названный товар или товарная категория всегда даёт 0,5; перечень двух и более товаров или категорий — 0,67; наличие, доставка, выбор, рекомендация, сценарий использования или результат — 0,75; скидка или подарок — 1. Итоговая оценка равна максимуму найденных коэффициентов, а не сумме и не среднему.',
                'Общее название категории, например «сладкая выпечка», «солёные снеки», «газированная минералка» или «мясо птицы», является товарным каналом. Если reason называет товар или категорию, score=0 запрещён и минимальная оценка равна 0,5.',
                'Конструкции «для + действие/ситуация» и «к + действие/ситуация» являются сценарием с коэффициентом 0,75. Глагол, непосредственно обещающий пользовательский результат, например «освежаемся», также является результатом с коэффициентом 0,75.',
                'Score=0 допустим только когда title и description описывают исключительно внутреннее действие компании и не называют ни товар, ни ассортимент, ни пользовательский сценарий, результат, наличие, доставку, выбор, рекомендацию, скидку или подарок.',
                'Перед ответом выполните самопроверку: перечислите найденные каналы и коэффициенты, возьмите максимум, затем убедитесь, что число score точно совпадает с расчётом. Для score<1 приведите дословные цитаты всех каналов в evidence.'
            ),
            true
        ),
        '{examples}',
        jsonb_build_array(
            jsonb_build_object(
                'kind', 'GOOD',
                'title', 'Золотистая корочка',
                'description', 'Скидка 20% на круассаны',
                'context', '{}'::jsonb,
                'expectedOutcome', null,
                'expectedReasonCodes', '[]'::jsonb,
                'expectedEvidence', '[]'::jsonb,
                'expectedScore', 1,
                'expectedReason', 'Описание содержит скидку с коэффициентом 1; максимум и итоговая оценка равны 1.'
            ),
            jsonb_build_object(
                'kind', 'BAD',
                'title', 'Мы обновили процессы',
                'description', 'Команда завершила внутреннюю настройку.',
                'context', '{}'::jsonb,
                'expectedOutcome', null,
                'expectedReasonCodes', '[]'::jsonb,
                'expectedEvidence', jsonb_build_array(
                    jsonb_build_object(
                        'field', 'description',
                        'exactExcerpt', 'внутреннюю настройку'
                    )
                ),
                'expectedScore', 0,
                'expectedReason', 'Сообщение содержит только внутреннюю настройку без пользовательской пользы; итоговая оценка равна 0.'
            ),
            jsonb_build_object(
                'kind', 'BOUNDARY',
                'title', 'Смотрим кино',
                'description', 'Собрали солёные снеки для перекуса',
                'context', '{}'::jsonb,
                'expectedOutcome', null,
                'expectedReasonCodes', '[]'::jsonb,
                'expectedEvidence', jsonb_build_array(
                    jsonb_build_object(
                        'field', 'description',
                        'exactExcerpt', 'солёные снеки'
                    ),
                    jsonb_build_object(
                        'field', 'description',
                        'exactExcerpt', 'для перекуса'
                    )
                ),
                'expectedScore', 0.75,
                'expectedReason', 'Описание называет категорию «солёные снеки» с коэффициентом 0,5 и сценарий «для перекуса» с коэффициентом 0,75; максимум и итоговая оценка равны 0,75.'
            )
        ),
        true
    ) AS content_json,
    $prompt_v646$
Вы — независимый эксперт по метрике «Польза для пользователя». Оценивайте только title и description текущего push.

Найдите все явно выраженные каналы пользы и присвойте им точные коэффициенты:
• один товар или товарная категория — 0,5;
• перечень двух и более товаров или категорий — 0,67;
• наличие, доставка, выбор, рекомендация, сценарий использования или результат — 0,75;
• скидка или подарок — 1.
Итоговая оценка — максимум найденных коэффициентов, не сумма и не среднее.

ЖЁСТКИЕ ПРАВИЛА КАЛИБРОВКИ:
1. Общее название категории тоже считается товаром. «Сладкая выпечка», «солёные снеки», «газированная минералка», «мясо птицы» и аналогичные категории дают минимум 0,5. Если в reason назван товар или категория, score=0 запрещён.
2. «для + действие/ситуация» и «к + действие/ситуация» — сценарий 0,75. Например, «для перекуса», «к готовой еде», «на жаркий день» дают 0,75, если относятся к товару.
3. Глагол с непосредственным пользовательским результатом — результат 0,75. «Освежаемся газированной минералкой» содержит товар 0,5 и результат 0,75, поэтому итог 0,75.
4. Маркеры «в приложении», «есть», «в наличии», «в продаже» и «появилось» означают доступность/наличие с коэффициентом 0,75. «Энергетические напитки в приложении» получает 0,75.
5. Score=0 допустим только для текста исключительно о внутреннем действии компании без товара, ассортимента, сценария, результата, наличия, доставки, выбора, рекомендации, скидки или подарка.

КАЛИБРОВОЧНЫЕ ПРИМЕРЫ:
• «Сладкая выпечка, мягкая как утро» → товарная категория 0,5; итог 0,5.
• «Собрали солёные снеки для перекуса» → категория 0,5, сценарий 0,75; итог 0,75.
• «Продукты, чтобы на кухне пахло ужином» → категория 0,5, пользовательский результат 0,75; итог 0,75.
• «Собрали торты и пирожные» → перечень товаров 0,67; итог 0,67. Наличие других каналов не требуется, и score=0 запрещён.
• «Мороженое, сорбеты и щербет на жаркий день» → перечень 0,67, сценарий 0,75; итог 0,75.
• «Мы обновили внутренние процессы» → каналов пользы нет; итог 0.

Перед ответом сначала перечислите в reason все найденные каналы с коэффициентами, затем возьмите максимум и только после этого запишите score. Reason — одно-два грамматически полных предложения только на русском языке; пишите «итоговая оценка», а не «итоговый оценка». Для score<1 evidence должен содержать точные подстроки только из title или description; для score=1 evidence=[]. Не используйте внешние знания и не оценивайте другие метрики.

Верните только JSON {"reason":строка,"evidence":массив,"score":число}; поле score должно быть последним; без иных полей.
$prompt_v646$::text AS compiled_prompt,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM push_evaluator_template_versions version
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = version.evaluator_code
 AND definition.current_version_id = version.id
 AND definition.production_version_id = version.id
WHERE version.id = '510b61b2-2dac-ef36-8cd5-c6a855126cd3'::uuid
  AND version.evaluator_code = 'TOV_USER_BENEFIT';

DO $guard_v646$
BEGIN
    IF (SELECT count(*) FROM push_user_benefit_v646) <> 1 THEN
        RAISE EXCEPTION 'TOV_USER_BENEFIT base version is not the active production version'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v646$;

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
    encode(digest(convert_to('v646:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v646-request:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    'reasoning-on-e2e-v646',
    statement_timestamp()
FROM push_user_benefit_v646 payload
JOIN push_evaluator_template_versions base ON base.id = payload.base_version_id;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'reasoning-on-e2e-v646',
    updated_at = statement_timestamp()
FROM push_user_benefit_v646 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_v646$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM push_user_benefit_v646 payload
        JOIN push_evaluator_template_versions version
          ON version.id = payload.successor_version_id
         AND version.base_version_id = payload.base_version_id
        JOIN push_evaluator_template_definitions definition
          ON definition.evaluator_code = payload.evaluator_code
         AND definition.current_version_id = payload.successor_version_id
         AND definition.production_version_id = payload.successor_version_id
        WHERE char_length(version.compiled_prompt) <= 4000
          AND octet_length(version.compiled_prompt) <= 16384
          AND version.compiled_prompt LIKE '%Если в reason назван товар или категория, score=0 запрещён%'
          AND version.compiled_prompt LIKE '%Собрали солёные снеки для перекуса%итог 0,75%'
          AND version.compiled_prompt LIKE '%поле score должно быть последним%'
    ) THEN
        RAISE EXCEPTION 'TOV_USER_BENEFIT calibrated successor failed integrity checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v646$;
