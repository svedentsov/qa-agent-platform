-- Forward-only calibration of push Russian-language correctness after the
-- model invented identical corrections and rejected a valid mixed-number list.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE push_russian_language_v650 ON COMMIT DROP AS
SELECT
    'TOV_RUSSIAN_LANGUAGE_CORRECTNESS'::varchar(100) AS evaluator_code,
    '3cc978db-2025-4fdc-9314-d8dc05d1f87f'::uuid AS base_version_id,
    'e05f9d91-8c66-4ea7-9391-a56d6f3c6760'::uuid AS successor_version_id,
    jsonb_set(
        jsonb_set(
            version.content_json,
            '{numericRubric,procedure}',
            jsonb_build_array(
                'Оцените title и description по четырём независимым характеристикам: O — орфография и опечатки; G — согласование, падеж, предлог и управление; L — лексическая сочетаемость и естественный выбор слова; S — синтаксическая законченность и порядок слов. Каждая характеристика равна 0 или 1, итог=(O+G+L+S)/4.',
                'Снижайте коэффициент только за конкретную наблюдаемую ошибку с отличающимся нормативным исправлением. Запрещено заявлять исправление, совпадающее с исходным фрагментом. Если вы не можете назвать правило и отличающееся исправление, не создавайте нарушение.',
                'Перечисление однородных существительных может содержать формы разного числа: «энергетики, тоник и лимонад без градусов» нормативно. Формы «оформлено 61 заказ» и «12 из 21 заказа» также нормативны. Слова «томаты» и «помидоры» — нормативные синонимы; не заменяйте одно другим. Пары число+существительное оценивает отдельная детерминированная проверка и здесь повторно не штрафуются.',
                'Не снижайте оценку за бренды, названия товаров, рекламный эллипсис, назывную или субстантивированную фразу, пунктуацию, длину, тон, метафору или стилистическое предпочтение без языковой ошибки. Заголовок «Молочное без лактозы» — допустимое субстантивированное название категории.',
                'Сначала назовите точные ошибки, коэффициенты и расчёт в reason, затем запишите score. При score=1 используйте полное русское предложение об отсутствии ошибок и evidence=[]. При score<1 evidence содержит дословные ошибочные фрагменты.'
            ),
            true
        ),
        '{examples}',
        jsonb_build_array(
            jsonb_build_object(
                'kind', 'GOOD',
                'title', 'Тонизирующий набор',
                'description', 'Привезём энергетики, тоник и лимонад без градусов',
                'context', '{}'::jsonb,
                'expectedOutcome', null,
                'expectedReasonCodes', '[]'::jsonb,
                'expectedEvidence', '[]'::jsonb,
                'expectedScore', 1,
                'expectedReason', 'В заголовке и описании нет ошибок русского языка; O=G=L=S=1, оценка 1.'
            ),
            jsonb_build_object(
                'kind', 'BAD',
                'title', 'Мы привезёт новинки',
                'description', 'Из азиатский кухня готовая блюда',
                'context', '{}'::jsonb,
                'expectedOutcome', null,
                'expectedReasonCodes', '[]'::jsonb,
                'expectedEvidence', jsonb_build_array(
                    jsonb_build_object('field', 'title', 'exactExcerpt', 'Мы привезёт новинки'),
                    jsonb_build_object('field', 'description', 'exactExcerpt', 'Из азиатский кухня готовая блюда')
                ),
                'expectedScore', 0,
                'expectedReason', 'В заголовке нарушено согласование сказуемого, а в описании — падежное согласование и порядок слов; O=G=L=S=0, оценка 0.'
            ),
            jsonb_build_object(
                'kind', 'BOUNDARY',
                'title', 'Восточная быстрая еда',
                'description', 'Привезём новое в азиатской готовой кухне',
                'context', '{}'::jsonb,
                'expectedOutcome', null,
                'expectedReasonCodes', '[]'::jsonb,
                'expectedEvidence', jsonb_build_array(
                    jsonb_build_object('field', 'title', 'exactExcerpt', 'Восточная быстрая еда'),
                    jsonb_build_object('field', 'description', 'exactExcerpt', 'Привезём новое в азиатской готовой кухне')
                ),
                'expectedScore', 0.5,
                'expectedReason', 'Орфография и законченность синтаксиса соблюдены: O=1 и S=1; управление и лексическая сочетаемость нарушены: G=0 и L=0; оценка 0,5.'
            )
        ),
        true
    ) AS content_json,
    $prompt_v650$
Вы — независимый эксперт по метрике «Корректность русского языка». Оценивайте только title и description текущего push.

Проверьте четыре независимые характеристики:
• O — орфография и опечатки;
• G — согласование, падеж, предлог и управление;
• L — лексическая сочетаемость и естественный выбор слова;
• S — синтаксическая законченность и порядок слов.
Каждая характеристика равна 0 или 1. Итог=(O+G+L+S)/4.

ОБЯЗАТЕЛЬНАЯ ЗАЩИТА ОТ ВЫДУМАННЫХ ОШИБОК:
1. Снижайте оценку только за наблюдаемый фрагмент, для которого можете назвать правило и отличающееся нормативное исправление.
2. Запрещено писать исправление, совпадающее с исходным текстом, например «Томаты» вместо «Томаты». Такой ответ неверен; при отсутствии другой ошибки верните 1.
3. Перечень «энергетики, тоник и лимонад без градусов» нормативен: однородные существительные могут иметь разное грамматическое число.
4. «оформлено 61 заказ», «12 из 21 заказа» и «7 из 21 заказа» нормативны. Пары число+существительное оценивает отдельная проверка и здесь повторно не штрафуются.
5. Слова «томаты» и «помидоры» — нормативные синонимы. Не заменяйте «томаты» на «помидоры» и не снижайте за это O или L.
6. «Молочное без лактозы» — допустимое субстантивированное название категории и не содержит ошибки согласования.
7. Бренды, названия товаров, рекламный эллипсис, назывные фразы, пунктуация, длина, тон и метафоры сами по себе не являются ошибками этой метрики.

Если конкретных ошибок нет, O=G=L=S=1 и score=1. Если ошибка есть, снизьте только соответствующую характеристику. Сначала напишите reason с точным фрагментом, правилом, коэффициентами и расчётом, затем запишите score.

Reason — одно-два полных предложения только на русском языке. При score=1 напишите: «В заголовке и описании нет ошибок русского языка; O=G=L=S=1, оценка 1». При score=1 evidence=[]; при score<1 evidence содержит точные исходные подстроки только из title или description.

Верните только JSON {"reason":строка,"evidence":массив,"score":число}; поле score должно быть последним; без иных полей.
$prompt_v650$::text AS compiled_prompt,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM push_evaluator_template_versions version
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = version.evaluator_code
 AND definition.current_version_id = version.id
 AND definition.production_version_id = version.id
WHERE version.id = '3cc978db-2025-4fdc-9314-d8dc05d1f87f'::uuid
  AND version.evaluator_code = 'TOV_RUSSIAN_LANGUAGE_CORRECTNESS';

DO $guard_v650$
BEGIN
    IF (SELECT count(*) FROM push_russian_language_v650) <> 1 THEN
        RAISE EXCEPTION 'TOV_RUSSIAN_LANGUAGE_CORRECTNESS base version is not active production'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v650$;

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
    encode(digest(convert_to('v650:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v650-request:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    'reasoning-on-e2e-v650',
    statement_timestamp()
FROM push_russian_language_v650 payload
JOIN push_evaluator_template_versions base ON base.id = payload.base_version_id;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'reasoning-on-e2e-v650',
    updated_at = statement_timestamp()
FROM push_russian_language_v650 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_v650$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM push_russian_language_v650 payload
        JOIN push_evaluator_template_versions version
          ON version.id = payload.successor_version_id
         AND version.base_version_id = payload.base_version_id
        JOIN push_evaluator_template_definitions definition
          ON definition.evaluator_code = payload.evaluator_code
         AND definition.current_version_id = payload.successor_version_id
         AND definition.production_version_id = payload.successor_version_id
        WHERE char_length(version.compiled_prompt) <= 4000
          AND octet_length(version.compiled_prompt) <= 16384
          AND version.compiled_prompt LIKE '%«Томаты» вместо «Томаты»%Такой ответ неверен%'
          AND version.compiled_prompt LIKE '%энергетики, тоник и лимонад без градусов%нормативен%'
          AND version.compiled_prompt LIKE '%«томаты» и «помидоры»%нормативные синонимы%'
          AND version.compiled_prompt LIKE '%Молочное без лактозы%допустимое субстантивированное название%'
          AND version.compiled_prompt LIKE '%поле score должно быть последним%'
    ) THEN
        RAISE EXCEPTION 'Push Russian-language calibrated successor failed integrity checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v650$;
