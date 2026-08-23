-- The canonical input contains user-insight text, but the existing Russian
-- language evaluator is intentionally scoped to the push title/description.
-- Add a separate immutable evaluator for language defects in the insight.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE push_insight_russian_language_v642 ON COMMIT DROP AS
SELECT
    'INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS'::VARCHAR(100) AS evaluator_code,
    '98c58b57-b30a-4618-8bad-bcbf290669fd'::UUID AS version_id,
    'STYLE'::VARCHAR(50) AS family_code,
    'Корректность русского языка в инсайте'::VARCHAR(200) AS label,
    'Проверяет орфографию, грамматику, управление, сочетаемость и естественность названия и описания пользовательского инсайта.'::TEXT AS description,
    jsonb_set(
        jsonb_set(
            jsonb_set(
                jsonb_set(
                    source.content_json,
                    '{objective}',
                    to_jsonb(
                        'Проверяет качество русского языка только в insight_title и insight_description, не оценивая формулировку самого push.'::text
                    ),
                    false
                ),
                '{applicability}',
                jsonb_build_array(
                    'Переданы непустые insight_title и insight_description.'
                ),
                false
            ),
            '{examples}',
            jsonb_build_array(
                jsonb_build_object(
                    'kind', 'GOOD',
                    'title', 'Часто выбирает молочные продукты',
                    'description', 'Молоко и творог встречаются в четырёх заказах за полгода.',
                    'context', '{}'::jsonb,
                    'expectedOutcome', NULL,
                    'expectedReasonCodes', '[]'::jsonb,
                    'expectedEvidence', '[]'::jsonb,
                    'expectedScore', 1,
                    'expectedReason', 'В названии и описании инсайта нет орфографических, грамматических, лексических или синтаксических ошибок; O=G=L=S=1, оценка 1.'
                ),
                jsonb_build_object(
                    'kind', 'BAD',
                    'title', 'Выбирает Сольёные снеки',
                    'description', 'В заказах повторяется один конкретный горячий блюдо.',
                    'context', '{}'::jsonb,
                    'expectedOutcome', NULL,
                    'expectedReasonCodes', '[]'::jsonb,
                    'expectedEvidence', '[]'::jsonb,
                    'expectedScore', 0.5,
                    'expectedReason', 'В названии есть орфографическая ошибка «Сольёные», а в описании нарушено согласование «один конкретный горячий блюдо»; O=0, G=0, L=1, S=1, оценка 0,5.'
                ),
                jsonb_build_object(
                    'kind', 'BOUNDARY',
                    'title', 'Выбирает большие бутылки газировки',
                    'description', 'Один и тот же крупный-format напиток встречается в трёх заказах.',
                    'context', '{}'::jsonb,
                    'expectedOutcome', NULL,
                    'expectedReasonCodes', '[]'::jsonb,
                    'expectedEvidence', '[]'::jsonb,
                    'expectedScore', 0.75,
                    'expectedReason', 'Смешанное написание «крупный-format» является явным графическим дефектом; O=0, G=L=S=1, оценка 0,75.'
                )
            ),
            false
        ),
        '{numericRubric}',
        jsonb_build_object(
            'rubricVersion', 'push-evaluator-numeric-rubric-v1',
            'judgeRole', 'Вы — независимый эксперт по качеству русского языка в пользовательском инсайте. Оценивайте только insight_title и insight_description.',
            'metricDefinition', 'Проверяет орфографию, грамматику, управление, сочетаемость и естественность названия и описания пользовательского инсайта.',
            'allowedInputs', jsonb_build_array(
                'insight_title, insight_description и locale; title и description push не оцениваются'
            ),
            'procedure', jsonb_build_array(
                'Оцените insight_title и insight_description по четырём характеристикам: O — явные орфографические, графические ошибки и опечатки; G — согласование, падеж, предлог и управление; L — лексическая сочетаемость и выбор слова; S — законченность синтаксиса и порядок слов. Каждая характеристика получает коэффициент от 0 до 1, итог=(O+G+L+S)/4.',
                'Не снижайте оценку за числа, названия брендов и товаров, допустимые сокращения или за саму аналитическую гипотезу. Не оценивайте достоверность инсайта, соответствие push инсайту, стиль push, пунктуацию push либо этичность персонализации.',
                'Явные смешения кириллицы и латиницы внутри обычного русского слова, например «крупный-format», относятся к O. Формы «Сольёные» и «один конкретный горячий блюдо» являются наблюдаемыми ошибками. Не исправляйте исходный текст молча: назовите каждый дефект и соответствующий коэффициент в reason.',
                'Если конкретных языковых ошибок нет, O=G=L=S=1 и score=1. Верните произвольное десятичное число 0…1 до 4 знаков; не округляйте к фиксированной ступени.',
                'Структурированный evidence для полей инсайта платформа пока не использует, поэтому всегда верните evidence=[]. Дословные ошибочные фрагменты укажите в reason.',
                'Рассчитайте текущее сообщение, не пример. score означает соблюдение критерия, а не уверенность модели.'
            ),
            'highScoreCriteria', jsonb_build_array('1=ошибок русского языка в инсайте нет.'),
            'lowScoreCriteria', jsonb_build_array('0=все четыре характеристики нарушены.'),
            'reasonPolicy', 'Только русский язык, одно-два предложения до 400 знаков и не менее двух русских слов. Назовите точные ошибочные фрагменты, коэффициенты O, G, L, S и расчёт оценки. При score=1 явно укажите отсутствие ошибок. Не пишите JSON или служебные поля внутри reason.',
            'evidencePolicy', 'Всегда верните пустой массив evidence. Ошибочные фрагменты из insight_title или insight_description дословно перечислите в reason.'
        ),
        false
    ) || jsonb_build_object(
        'sourceTrace', jsonb_build_object(
            'traceVersion', 'push-evaluator-source-trace-v1',
            'sourceClauseIds', jsonb_build_array('PUSH-008'),
            'sourceDigests', source.content_json #> '{sourceTrace,sourceDigests}',
            'scopeStatement', 'Проверяет качество русского языка в названии и описании пользовательского инсайта.',
            'contributionOwner', 'INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS',
            'overlapExclusions', jsonb_build_array(
                'TOV_RUSSIAN_LANGUAGE_CORRECTNESS остаётся владельцем проверки текста push.',
                'INSIGHT_TITLE_DESCRIPTION_ALIGNMENT остаётся владельцем семантической согласованности двух полей инсайта.'
            )
        )
    ) AS content_json,
    $insight_russian_prompt_v642$
Вы — независимый эксперт по качеству русского языка в пользовательском инсайте. Оценивайте только insight_title и insight_description.
INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS · Проверяет орфографию, грамматику, управление, сочетаемость и естественность названия и описания пользовательского инсайта.
Разрешённые входы: insight_title, insight_description и locale. Не оценивайте title и description push, достоверность инсайта, соответствие push инсайту, стиль push или итоговый вердикт.

ОЦЕНКА:
• O — явные орфографические, графические ошибки и опечатки.
• G — согласование, падеж, предлог и управление.
• L — лексическая сочетаемость и выбор слова.
• S — законченность синтаксиса и порядок слов.
Каждая характеристика получает коэффициент от 0 до 1. Итог=(O+G+L+S)/4. Если ошибок нет, O=G=L=S=1 и score=1. Верните произвольное десятичное число 0…1 до 4 знаков.

Не снижайте оценку за числа, названия брендов и товаров, допустимые сокращения или за саму аналитическую гипотезу. Явные смешения кириллицы и латиницы внутри обычного русского слова, например «крупный-format», относятся к O. Формы «Сольёные» и «один конкретный горячий блюдо» являются наблюдаемыми ошибками. Не исправляйте их молча.

Примеры калибруют шкалу, но не являются данными текущего сообщения:
GOOD: insight_title="Часто выбирает молочные продукты"; insight_description="Молоко и творог встречаются в четырёх заказах за полгода." → O=G=L=S=1, score=1.
BAD: insight_title="Выбирает Сольёные снеки"; insight_description="В заказах повторяется один конкретный горячий блюдо." → O=0, G=0, L=1, S=1, score=0.5.
BOUNDARY: insight_description="Один и тот же крупный-format напиток встречается в трёх заказах." → O=0, G=L=S=1, score=0.75.

Reason: только русский язык, одно-два предложения до 400 знаков и не менее двух русских слов. Назовите дословные ошибочные фрагменты, коэффициенты O, G, L, S и расчёт оценки. При score=1 явно укажите отсутствие ошибок.
Evidence: всегда пустой массив; структурированное evidence для полей инсайта платформа пока не использует.
JSON {"reason":строка,"evidence":[],"score":число}; score последним; без иных полей.
$insight_russian_prompt_v642$::TEXT AS compiled_prompt,
    source.model_configuration_json,
    jsonb_set(
        jsonb_set(
            source.runtime_configuration_json,
            '{inputs}',
            jsonb_build_array(
                jsonb_build_object(
                    'name', 'insight_title',
                    'source', 'INSIGHT_TITLE',
                    'required', true
                ),
                jsonb_build_object(
                    'name', 'insight_description',
                    'source', 'INSIGHT_DESCRIPTION',
                    'required', true
                ),
                jsonb_build_object(
                    'name', 'locale',
                    'source', 'LOCALE',
                    'required', true
                )
            ),
            false
        ),
        '{output,evidenceRequired}',
        'false'::jsonb,
        false
    ) AS runtime_configuration_json
FROM push_evaluator_template_versions source
WHERE source.id = '78a50074-bdd8-bffe-2310-3c4a9a73c2e0'::UUID
  AND source.evaluator_code = 'TOV_RUSSIAN_LANGUAGE_CORRECTNESS';

DO $guard_insight_russian_language_v642$
BEGIN
    IF (SELECT count(*) FROM push_insight_russian_language_v642) <> 1
       OR EXISTS (
           SELECT 1 FROM push_evaluator_template_definitions
           WHERE evaluator_code = 'INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS'
       )
       OR EXISTS (
           SELECT 1 FROM push_evaluator_template_versions
           WHERE id = '98c58b57-b30a-4618-8bad-bcbf290669fd'::UUID
       ) THEN
        RAISE EXCEPTION 'INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS cannot be seeded'
            USING ERRCODE = '23514';
    END IF;
END
$guard_insight_russian_language_v642$;

INSERT INTO push_evaluator_template_definitions (
    evaluator_code, family_code, label, description, lifecycle_state,
    definition_revision, current_version_id, production_version_id,
    idempotency_key_hash, request_fingerprint,
    created_by, created_at, updated_by, updated_at
)
SELECT
    payload.evaluator_code,
    payload.family_code,
    payload.label,
    payload.description,
    'ACTIVE',
    1,
    NULL,
    NULL,
    encode(digest(convert_to('v642-definition-key:' || payload.evaluator_code, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v642-definition-request:' || payload.evaluator_code, 'UTF8'), 'sha256'), 'hex'),
    'push-insight-russian-language-v642',
    TIMESTAMPTZ '2026-08-25 07:05:00+00',
    'push-insight-russian-language-v642',
    TIMESTAMPTZ '2026-08-25 07:05:00+00'
FROM push_insight_russian_language_v642 payload;

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
)
SELECT
    payload.version_id,
    payload.evaluator_code,
    1,
    NULL,
    payload.content_json->>'contentVersion',
    payload.content_json,
    trim(payload.compiled_prompt),
    encode(digest(convert_to(payload.content_json::text, 'UTF8'), 'sha256'), 'hex'),
    encode(
        digest(
            convert_to('PQEV1', 'UTF8')
            || int4send(octet_length(convert_to(trim(payload.compiled_prompt), 'UTF8')))
            || convert_to(trim(payload.compiled_prompt), 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    payload.model_configuration_json,
    payload.runtime_configuration_json,
    '[]'::jsonb,
    encode(digest(convert_to('v642-version-key:' || payload.evaluator_code, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v642-version-request:' || payload.evaluator_code, 'UTF8'), 'sha256'), 'hex'),
    'push-insight-russian-language-v642',
    TIMESTAMPTZ '2026-08-25 07:05:00+00'
FROM push_insight_russian_language_v642 payload;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.version_id,
    production_version_id = payload.version_id,
    definition_revision = 2,
    updated_by = 'push-insight-russian-language-v642',
    updated_at = TIMESTAMPTZ '2026-08-25 07:05:00+00'
FROM push_insight_russian_language_v642 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id IS NULL
  AND definition.production_version_id IS NULL;

DO $verify_insight_russian_language_v642$
BEGIN
    IF (
        SELECT count(*)
        FROM push_insight_russian_language_v642 payload
        JOIN push_evaluator_template_definitions definition
          ON definition.evaluator_code = payload.evaluator_code
        JOIN push_evaluator_template_versions version
          ON version.id = payload.version_id
         AND version.evaluator_code = payload.evaluator_code
        WHERE definition.lifecycle_state = 'ACTIVE'
          AND definition.current_version_id = version.id
          AND definition.production_version_id = version.id
          AND version.version_number = 1
          AND version.base_version_id IS NULL
          AND version.runtime_configuration_json->>'mechanism' = 'LLM'
          AND version.runtime_configuration_json#>>'{output,evidenceRequired}' = 'false'
          AND version.runtime_configuration_json#>>'{output,scoreScale,mode}' = 'CONTINUOUS'
          AND version.runtime_configuration_json->'inputs' @> '[{"name":"insight_title","source":"INSIGHT_TITLE","required":true}]'::jsonb
          AND version.runtime_configuration_json->'inputs' @> '[{"name":"insight_description","source":"INSIGHT_DESCRIPTION","required":true}]'::jsonb
          AND NOT EXISTS (
              SELECT 1
              FROM jsonb_array_elements(version.runtime_configuration_json->'inputs') input
              WHERE input->>'source' IN ('TITLE', 'DESCRIPTION', 'PROJECT_REFERENCE')
          )
          AND position('крупный-format' IN version.compiled_prompt) > 0
          AND position('Сольёные' IN version.compiled_prompt) > 0
          AND position('один конкретный горячий блюдо' IN version.compiled_prompt) > 0
          AND position('"score":число' IN version.compiled_prompt) > 0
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
    ) <> 1 THEN
        RAISE EXCEPTION 'Insight Russian-language evaluator seed failed'
            USING ERRCODE = '23514';
    END IF;
END
$verify_insight_russian_language_v642$;
