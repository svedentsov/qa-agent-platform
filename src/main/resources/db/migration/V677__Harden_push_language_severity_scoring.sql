-- Replace record-level push-language calibrations and the four binary-axis
-- average with a severity-aware continuous score. Insight-language scoring is
-- intentionally unchanged: it has a separate input/evidence contract.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE push_language_hardening_v677 ON COMMIT DROP AS
SELECT
    definition.evaluator_code,
    definition.description AS base_description,
    version.id AS base_version_id,
    version.content_version,
    version.content_json,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json,
    'Проверяет орфографию, морфологию, управление, синтаксис и '
        || 'нормативную лексическую сочетаемость русского push-текста.'
        AS description,
    $push_language_prompt_v677$
Вы — независимый редактор русского языка. Выполните только TOV_RUSSIAN_LANGUAGE_CORRECTNESS для текущих title и description.

ОБЛАСТЬ ПРОВЕРКИ
Проверяйте только наблюдаемые языковые дефекты:
• орфографию, опечатки и смешение письменностей;
• согласование, словоформу и морфологию;
• падежное управление и выбор предлога;
• синтаксическую завершённость и естественный порядок слов;
• нормативную лексическую сочетаемость и идиоматичность.

НЕ ОЦЕНИВАЙТЕ
Пунктуацию, длину, тон, пользу, конкретность, фактическую достоверность, метафорическую выразительность, повтор смысла и связь заголовка с описанием. Бренд, товарное название, рекламный эллипсис и назывная фраза не являются ошибкой без конкретного языкового основания. Не используйте внешние знания.

АЛГОРИТМ
1. Прочитайте весь title и description и найдите все самостоятельные языковые дефекты. Для каждого дефекта должны существовать: дословный фрагмент, название языковой проблемы и отличающееся нормативное исправление. Если исправление совпадает с исходным фрагментом, дефекта нет.
2. Назначьте каждому подтверждённому дефекту непрерывную тяжесть p от 0,05 до 0,80: 0,05–0,20 — локальная шероховатость; 0,21–0,45 — явная ошибка, не мешающая понять смысл; 0,46–0,65 — несколько связанных ошибок или заметно затруднённое понимание; 0,66–0,80 — смысл фрагмента почти неразбираем.
3. Если дефектов нет, score=1. Иначе score = 1 − min(1; p_max + 0,35 × сумма остальных p). Не округляйте к четвертям: верните вычисленное десятичное значение 0…1 максимум с четырьмя знаками.
4. Один явный дефект управления или сочетаемости не может дать score выше 0,79. Несколько явных дефектов либо один смыслоразрушающий дефект не могут дать score выше 0,50.
5. В reason по-русски кратко назовите все дефекты, их тяжесть и нормативные исправления. Не повторяйте числовое поле score в reason. При score<1 evidence содержит точные исходные цитаты; при score=1 evidence=[].

КАЛИБРОВКА, НЕ ГОТОВЫЕ ОТВЕТЫ
GOOD: title="Готовые блюда к ужину", description="Привезём супы и салаты" — языковых дефектов нет, score=1.
BAD: title="Мы привезёт продукты", description="Выберите блюдо для семейный ужин" — две явные ошибки согласования/управления, score около 0,18.
BOUNDARY: title="Ужин уже рядом", description="Привезём продукты к вашего ужина" — одна явная ошибка управления, score около 0,68.
Примеры задают только границы шкалы. Оценивайте текущее сообщение и не ищите дословного совпадения с примером.

Верните только JSON {"reason":строка,"evidence":массив,"score":число}. Поле score должно быть последним. Не возвращайте status, verdict, weight, penalty или внутренние рассуждения.
$push_language_prompt_v677$::text AS compiled_prompt,
    jsonb_build_array(
        jsonb_build_object(
            'kind', 'GOOD',
            'title', 'Готовые блюда к ужину',
            'description', 'Привезём супы и салаты',
            'context', '{}'::jsonb,
            'expectedOutcome', NULL,
            'expectedReasonCodes', '[]'::jsonb,
            'expectedEvidence', '[]'::jsonb,
            'expectedScore', 1,
            'expectedReason',
                'Языковых дефектов в заголовке и описании нет.'
        ),
        jsonb_build_object(
            'kind', 'BAD',
            'title', 'Мы привезёт продукты',
            'description', 'Выберите блюдо для семейный ужин',
            'context', '{}'::jsonb,
            'expectedOutcome', NULL,
            'expectedReasonCodes', '[]'::jsonb,
            'expectedEvidence', jsonb_build_array(
                jsonb_build_object(
                    'field', 'title',
                    'exactExcerpt', 'Мы привезёт продукты'
                ),
                jsonb_build_object(
                    'field', 'description',
                    'exactExcerpt', 'для семейный ужин'
                )
            ),
            'expectedScore', 0.18,
            'expectedReason',
                'Нарушены согласование сказуемого и падежное управление.'
        ),
        jsonb_build_object(
            'kind', 'BOUNDARY',
            'title', 'Ужин уже рядом',
            'description', 'Привезём продукты к вашего ужина',
            'context', '{}'::jsonb,
            'expectedOutcome', NULL,
            'expectedReasonCodes', '[]'::jsonb,
            'expectedEvidence', jsonb_build_array(
                jsonb_build_object(
                    'field', 'description',
                    'exactExcerpt', 'к вашего ужина'
                )
            ),
            'expectedScore', 0.68,
            'expectedReason',
                'Нарушено падежное управление; нормативно: «к вашему ужину».'
        )
    ) AS examples,
    jsonb_build_object(
        'rubricVersion', 'push-evaluator-numeric-rubric-v1',
        'judgeRole',
            'Вы — независимый редактор русского языка.',
        'metricDefinition',
            'Проверяет орфографию, морфологию, управление, синтаксис и '
            || 'нормативную лексическую сочетаемость русского push-текста.',
        'allowedInputs', jsonb_build_array('title', 'description'),
        'procedure', jsonb_build_array(
            'Найдите все наблюдаемые языковые дефекты и подтвердите каждый '
            || 'точной цитатой и отличающимся нормативным исправлением.',
            'Назначьте каждому дефекту непрерывную тяжесть от 0,05 до 0,80.',
            'Вычислите score как 1 минус максимальная тяжесть и 35 процентов '
            || 'суммы тяжести остальных дефектов, с ограничением 0…1.',
            'Не округляйте score к четвертям и не используйте record-level '
            || 'whitelist или blacklist.',
            'Не оценивайте пунктуацию, стиль, смысл, метафоры, факты, пользу '
            || 'или связь частей.',
            'Верните русский reason, точный evidence и numeric score последним.'
        ),
        'highScoreCriteria', jsonb_build_array(
            'Высокий score требует отсутствия подтверждённых языковых дефектов.'
        ),
        'lowScoreCriteria', jsonb_build_array(
            'Score снижается по тяжести и числу подтверждённых дефектов.'
        ),
        'reasonPolicy',
            'Только русский язык; назовите дефект, тяжесть и отличающееся '
            || 'нормативное исправление. Не повторяйте numeric score.',
        'evidencePolicy',
            'score=1 требует evidence=[]; score<1 требует точные дословные '
            || 'цитаты только из title/description с occurrence=1.'
    ) AS numeric_rubric
FROM push_evaluator_template_definitions definition
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id
WHERE definition.evaluator_code = 'TOV_RUSSIAN_LANGUAGE_CORRECTNESS'
  AND definition.lifecycle_state = 'ACTIVE';

DO $guard_v677$
BEGIN
    IF (SELECT count(*) FROM push_language_hardening_v677) <> 1 THEN
        RAISE EXCEPTION 'Expected one active push-language base version'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v677$;

CREATE TEMP TABLE push_language_successor_v677 ON COMMIT DROP AS
SELECT
    payload.*,
    gen_random_uuid() AS successor_version_id,
    jsonb_set(
        jsonb_set(
            jsonb_set(
                jsonb_set(
                    jsonb_set(
                        payload.content_json,
                        '{objective}',
                        to_jsonb(payload.description),
                        true
                    ),
                    '{examples}',
                    payload.examples,
                    true
                ),
                '{numericRubric}',
                payload.numeric_rubric,
                true
            ),
            '{rendererConfiguration,promptTemplate}',
            to_jsonb(payload.compiled_prompt),
            true
        ),
        '{sourceTrace,scopeStatement}',
        to_jsonb(payload.description),
        true
    ) AS successor_content_json
FROM push_language_hardening_v677 payload;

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
    encode(digest(convert_to(payload.successor_content_json::text, 'UTF8'),
                  'sha256'), 'hex'),
    encode(digest(convert_to('PQEV1', 'UTF8')
        || int4send(octet_length(convert_to(payload.compiled_prompt, 'UTF8')))
        || convert_to(payload.compiled_prompt, 'UTF8'), 'sha256'), 'hex'),
    payload.model_configuration_json,
    payload.runtime_configuration_json,
    payload.lint_issues_json,
    encode(digest(convert_to('v677:' || payload.successor_version_id::text,
                             'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v677-request:'
        || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    'samokat-language-severity-v677',
    statement_timestamp()
FROM push_language_successor_v677 payload;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'samokat-language-severity-v677',
    updated_at = statement_timestamp()
FROM push_language_successor_v677 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_v677$
DECLARE
    invalid_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_count
      FROM push_language_successor_v677 payload
      JOIN push_evaluator_template_versions version
        ON version.id = payload.successor_version_id
       AND version.base_version_id = payload.base_version_id
      JOIN push_evaluator_template_definitions definition
        ON definition.evaluator_code = payload.evaluator_code
       AND definition.current_version_id = payload.successor_version_id
       AND definition.production_version_id = payload.successor_version_id
     WHERE version.content_json #>> '{rendererConfiguration,promptTemplate}'
               <> version.compiled_prompt
        OR version.content_json #>> '{numericRubric,metricDefinition}'
               <> payload.description
        OR version.content_json #>> '{sourceTrace,scopeStatement}'
               <> payload.description
        OR jsonb_array_length(version.content_json->'examples') <> 3
        OR version.content_json #>> '{examples,1,expectedScore}' <> '0.18'
        OR version.content_json #>> '{examples,2,expectedScore}' <> '0.68'
        OR version.compiled_prompt NOT LIKE '%не может дать score выше 0,79%'
        OR version.compiled_prompt NOT LIKE '%Не округляйте к четвертям%'
        OR version.compiled_prompt NOT LIKE '%Поле score должно быть последним%'
        OR version.compiled_prompt LIKE '%Овощи на плиту%'
        OR version.compiled_prompt LIKE '%Агуша для малыша%'
        OR version.compiled_prompt LIKE '%Мандарины в Самокате%'
        OR version.compiled_prompt LIKE '%верните ДОСЛОВНО%'
        OR version.compiled_prompt LIKE '%O=1, G=1, L=1, S=1%'
        OR char_length(version.compiled_prompt) > 5000
        OR octet_length(version.compiled_prompt) > 20000
        OR version.runtime_configuration_json #>>
               '{output,scoreScale,mode}' <> 'CONTINUOUS'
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
        RAISE EXCEPTION 'Push-language severity successor failed checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v677$;
