-- Real insight-aware E2E exposed an ownership conflict: the campaign-audience
-- evaluator penalised a per-user claim even when the row insight supported it.
-- Publish an immutable successor that evaluates only group/segment claims.

CREATE TEMP TABLE push_audience_scope_payload_v641 ON COMMIT DROP AS
SELECT
    'TOV_AUDIENCE_ASSUMPTION_GROUNDING'::VARCHAR(100) AS evaluator_code,
    'e0bb5681-32ee-4d15-b35f-1265739b8b4e'::UUID AS base_version_id,
    '6f4affae-e8b5-4747-9d01-9bf37d62cff6'::UUID AS successor_version_id,
    version.version_number + 1 AS version_number,
    version.content_version,
    jsonb_set(
        jsonb_set(
            jsonb_set(
                jsonb_set(
                    version.content_json,
                    '{objective}',
                    to_jsonb(
                        'Проверяет только обобщения о группе или сегменте аудитории по подтверждённому контексту кампании. Персональные утверждения о конкретном получателе оценивают insight-aware проверки.'::text
                    ),
                    false
                ),
                '{numericRubric,metricDefinition}',
                to_jsonb(
                    'Проверяет только обобщения о группе или сегменте аудитории по подтверждённым данным кампании; персональные утверждения о конкретном получателе находятся вне этой метрики.'::text
                ),
                false
            ),
            '{numericRubric,procedure}',
            jsonb_build_array(
                'Шаг 1. Найдите только коллективное утверждение: «все мамы», «каждая семья», «люди вашего возраста», «такие, как вы» и аналоги. Назначение подборки («для будущих мам») не является утверждением о группе. Формулировки о конкретном получателе — «ваш», «привычный», «любимый», «как обычно» и вопрос о его состоянии — вне этой метрики: их проверяют TOV_PERSONALIZATION_GROUNDING и TOV_PERSONALIZATION_CONFIDENCE. Не штрафуйте их здесь повторно.',
                'Шаг 2. Сверьте каждое групповое утверждение с exact audience context: подтверждённое получает 1, частично подтверждённое — дробное значение, неподтверждённое — 0; итог равен среднему.',
                'Если после исключений групповых утверждений нет, score=1 и evidence=[].',
                'Score означает соблюдение, не уверенность. 0 допустим только при коэффициенте 0 у всех групповых единиц; частичное соблюдение: 0<score<1.',
                'Верните произвольное десятичное число 0…1 до 4 знаков; не округляйте к фиксированной ступени.',
                'Рассчитайте текущее сообщение, не пример. При score=0 перечислите все групповые единицы и обоснуйте нулевой коэффициент каждой.',
                'САМОПРОВЕРКА: «Пополняем её привычными продуктами» — персональное утверждение, поэтому здесь score=1; его оценивают insight-aware проверки. «Все мамы выбирают это» — групповое обобщение и без подтверждённого сегмента получает 0.'
            ),
            false
        ),
        '{sourceTrace,scopeStatement}',
        to_jsonb(
            'Проверяет только неподтверждённые обобщения о группе или сегменте аудитории; персональные утверждения принадлежат insight-aware проверкам.'::text
        ),
        false
    ) AS content_json,
    replace(
        replace(
            replace(
                version.compiled_prompt,
                'Проверяет предположения о группе или конкретном адресате по подтверждённым данным аудитории кампании.',
                'Проверяет только обобщения о группе или сегменте аудитории по подтверждённым данным кампании; персональные утверждения о конкретном получателе находятся вне этой метрики.'
            ),
            'Отделите назначение подборки от утверждения о получателе и читайте оба поля вместе. «Всё для будущих мам» и «для вашей домашней выпечки» называют назначение ассортимента, а не привычку получателя, и получают 1. Обычные «для вас», «ваш заказ», товар, скидка и доставка — не допущения. Юридическая или возрастная маркировка тоже не является допущением. Но «любимый/привычный продукт», «ваша вода», «для вашего рациона», «как всегда», «вернулись с работы?» и «Важное» + «для вас» приписывают предпочтение, привычку, состояние или важность. Каждую такую единицу сверяйте с exact audience context: нет подтверждения — 0; итог — среднее.',
            'Шаг 1. Найдите только коллективное утверждение: «все мамы», «каждая семья», «люди вашего возраста», «такие, как вы» и аналоги. Назначение подборки («для будущих мам») не является утверждением о группе. Формулировки о конкретном получателе — «ваш», «привычный», «любимый», «как обычно» и вопрос о его состоянии — вне этой метрики: их проверяют TOV_PERSONALIZATION_GROUNDING и TOV_PERSONALIZATION_CONFIDENCE. Не штрафуйте их здесь повторно.
•Шаг 2. Сверьте каждое групповое утверждение с exact audience context: подтверждённое получает 1, частично подтверждённое — дробное значение, неподтверждённое — 0; итог равен среднему.'
        ),
        'Если после исключений нет предположений о группе или адресате, score=1.',
        'Если после исключений групповых утверждений нет, score=1 и evidence=[].'
    ) AS compiled_prompt,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM push_evaluator_template_versions version
WHERE version.id = 'e0bb5681-32ee-4d15-b35f-1265739b8b4e'::UUID
  AND version.evaluator_code = 'TOV_AUDIENCE_ASSUMPTION_GROUNDING';

UPDATE push_audience_scope_payload_v641
SET compiled_prompt = replace(
    compiled_prompt,
    'САМОПРОВЕРКА: «Всё для будущих мам» — назначение подборки, а не свойство получателя: score=1. Но «любимый/привычный продукт», «ваша вода», «для вашего рациона», «как всегда», «вернулись с работы?» и связка «Важное» + «для вас» прямо приписывают адресату предпочтение, привычку, состояние или важность; без exact audience context их коэффициент 0. Обычные «для вас» и «ваш заказ» сами по себе нейтральны.',
    'САМОПРОВЕРКА: «Пополняем её привычными продуктами» — персональное утверждение, поэтому здесь score=1; его оценивают insight-aware проверки. «Все мамы выбирают это» — групповое обобщение и без подтверждённого сегмента получает 0.'
);

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
)
SELECT
    payload.successor_version_id,
    payload.evaluator_code,
    payload.version_number,
    payload.base_version_id,
    payload.content_version,
    payload.content_json,
    payload.compiled_prompt,
    encode(digest(convert_to(payload.content_json::text, 'UTF8'), 'sha256'), 'hex'),
    encode(
        digest(
            convert_to('PQEV1', 'UTF8')
            || int4send(octet_length(convert_to(payload.compiled_prompt, 'UTF8')))
            || convert_to(payload.compiled_prompt, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    payload.model_configuration_json,
    payload.runtime_configuration_json,
    payload.lint_issues_json,
    encode(digest(convert_to('v641-version-key:' || payload.evaluator_code, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v641-version-request:' || payload.evaluator_code, 'UTF8'), 'sha256'), 'hex'),
    'push-audience-scope-v641',
    TIMESTAMPTZ '2026-08-25 07:00:00+00'
FROM push_audience_scope_payload_v641 payload;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'push-audience-scope-v641',
    updated_at = TIMESTAMPTZ '2026-08-25 07:00:00+00'
FROM push_audience_scope_payload_v641 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_audience_scope_v641$
BEGIN
    IF (
        SELECT count(*)
        FROM push_audience_scope_payload_v641 payload
        JOIN push_evaluator_template_versions version
          ON version.id = payload.successor_version_id
         AND version.evaluator_code = payload.evaluator_code
        JOIN push_evaluator_template_definitions definition
          ON definition.evaluator_code = payload.evaluator_code
        WHERE version.base_version_id = payload.base_version_id
          AND position('только коллективное утверждение' IN version.compiled_prompt) > 0
          AND position('Пополняем её привычными продуктами' IN version.compiled_prompt) > 0
          AND position('Не штрафуйте их здесь повторно' IN version.compiled_prompt) > 0
          AND position('без exact audience context их коэффициент 0' IN version.compiled_prompt) = 0
          AND char_length(version.compiled_prompt) <= 4000
          AND octet_length(version.compiled_prompt) <= 16384
          AND version.prompt_digest = encode(
              digest(
                  convert_to('PQEV1', 'UTF8')
                  || int4send(octet_length(convert_to(version.compiled_prompt, 'UTF8')))
                  || convert_to(version.compiled_prompt, 'UTF8'),
                  'sha256'
              ),
              'hex'
          )
          AND definition.current_version_id = payload.successor_version_id
          AND definition.production_version_id = payload.successor_version_id
    ) <> 1 THEN
        RAISE EXCEPTION 'Audience assumption scope publication failed'
            USING ERRCODE = '23514';
    END IF;
END
$verify_audience_scope_v641$;
