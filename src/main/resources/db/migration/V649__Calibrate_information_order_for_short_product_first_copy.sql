-- Forward-only calibration for a false zero on a short, product-first push.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE push_information_order_v649 ON COMMIT DROP AS
SELECT
    'TOV_INFORMATION_ORDER'::varchar(100) AS evaluator_code,
    '0a5cc010-557f-4735-be7c-cf2565ddc6cb'::uuid AS base_version_id,
    'eedb138e-a584-42dc-a9b1-c7f45a9f3ea4'::uuid AS successor_version_id,
    jsonb_set(
        jsonb_set(
            version.content_json,
            '{numericRubric,procedure}',
            jsonb_build_array(
                'Найдите ключевой товар, предложение, пользу и обязательные условия. Если товар или предложение находится в заголовке либо начинается с первых слов короткого описания, информация расположена рано и score=1.',
                'Сценарий или уточнение в конце короткого односоставного описания не считается спрятанной пользой, когда товар уже назван в начале. Формула «Собрали [товар] для [сценария]» получает 1 по порядку информации.',
                'Score=0 допустим только если все ключевые элементы находятся в конце длинного текста после самостоятельного постороннего вступления. Если часть элементов ранняя, а часть действительно спрятана, используйте промежуточное значение.',
                'Если ключевой пользы или условий нет, score=1: отсутствие пользы оценивает отдельная проверка. Не оценивайте качество самой пользы, только её позицию.',
                'Сначала перечислите позиции всех найденных элементов и вычислите оценку, затем напишите reason и только после этого score. При score<1 evidence содержит точный скрытый фрагмент.'
            ),
            true
        ),
        '{examples}',
        jsonb_build_array(
            jsonb_build_object(
                'kind', 'GOOD',
                'title', 'Творожные десерты',
                'description', 'Собрали творожные глазированные десерты для уютного вечера',
                'context', '{}'::jsonb,
                'expectedOutcome', null,
                'expectedReasonCodes', '[]'::jsonb,
                'expectedEvidence', '[]'::jsonb,
                'expectedScore', 1,
                'expectedReason', 'Товар назван в начале короткого описания, а сценарий лишь уточняет его; порядок информации соблюдён, оценка 1.'
            ),
            jsonb_build_object(
                'kind', 'BAD',
                'title', 'Новости недели',
                'description', 'Мы долго рассказывали о внутренних обновлениях команды и витрины, а скидка 20% на кофе указана только в самом конце.',
                'context', '{}'::jsonb,
                'expectedOutcome', null,
                'expectedReasonCodes', '[]'::jsonb,
                'expectedEvidence', jsonb_build_array(
                    jsonb_build_object(
                        'field', 'description',
                        'exactExcerpt', 'скидка 20% на кофе'
                    )
                ),
                'expectedScore', 0,
                'expectedReason', 'Вся ключевая польза «скидка 20% на кофе» спрятана после длинного постороннего вступления; оценка 0.'
            ),
            jsonb_build_object(
                'kind', 'BOUNDARY',
                'title', 'Подборка недели',
                'description', 'Кофе уже в приложении; после описания ассортимента указана скидка 20%.',
                'context', '{}'::jsonb,
                'expectedOutcome', null,
                'expectedReasonCodes', '[]'::jsonb,
                'expectedEvidence', jsonb_build_array(
                    jsonb_build_object(
                        'field', 'description',
                        'exactExcerpt', 'скидка 20%'
                    )
                ),
                'expectedScore', 0.5,
                'expectedReason', 'Товар и наличие указаны в начале, но скидка размещена позже; часть ключевой информации расположена рано, оценка 0,5.'
            )
        ),
        true
    ) AS content_json,
    $prompt_v649$
Вы — независимый эксперт по метрике «Порядок информации». Оценивайте только расположение ключевого товара, предложения, пользы и обязательных условий в title и description.

ПРАВИЛА:
1. Если товар или предложение находится в заголовке либо начинается с первых слов короткого описания, информация расположена рано и score=1.
2. Сценарий или уточнение в конце короткого односоставного описания не считается спрятанной пользой, если товар уже назван в начале. «Собрали творожные глазированные десерты для уютного вечера» получает 1: товар идёт сразу, сценарий его уточняет.
3. Score=0 допустим только когда каждый ключевой элемент спрятан в конце длинного текста после самостоятельного постороннего вступления. Если часть элементов размещена рано, используйте промежуточную оценку.
4. Если ключевой пользы или условий нет, score=1: отсутствие пользы оценивает другая проверка.
5. Не оценивайте привлекательность, грамматику или полноту пользы — только порядок.

КАЛИБРОВКА:
• title «Творожные десерты», description «Собрали творожные глазированные десерты для уютного вечера» → 1.
• title «Новости недели», длинное описание внутренних обновлений, в самом конце «скидка 20% на кофе» → 0.
• товар и наличие в начале, но скидка после отдельного длинного блока → промежуточная оценка.

Сначала найдите все ключевые элементы и их позиции, затем определите оценку. Reason — одно-два полных предложения только на русском языке. При score=1 evidence=[]; при score<1 приведите точную подстроку скрытого элемента только из title или description.

Верните только JSON {"reason":строка,"evidence":массив,"score":число}; поле score должно быть последним; без иных полей.
$prompt_v649$::text AS compiled_prompt,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM push_evaluator_template_versions version
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = version.evaluator_code
 AND definition.current_version_id = version.id
 AND definition.production_version_id = version.id
WHERE version.id = '0a5cc010-557f-4735-be7c-cf2565ddc6cb'::uuid
  AND version.evaluator_code = 'TOV_INFORMATION_ORDER';

DO $guard_v649$
BEGIN
    IF (SELECT count(*) FROM push_information_order_v649) <> 1 THEN
        RAISE EXCEPTION 'TOV_INFORMATION_ORDER base version is not active production'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v649$;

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
    encode(digest(convert_to('v649:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v649-request:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    'reasoning-on-e2e-v649',
    statement_timestamp()
FROM push_information_order_v649 payload
JOIN push_evaluator_template_versions base ON base.id = payload.base_version_id;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'reasoning-on-e2e-v649',
    updated_at = statement_timestamp()
FROM push_information_order_v649 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_v649$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM push_information_order_v649 payload
        JOIN push_evaluator_template_versions version
          ON version.id = payload.successor_version_id
         AND version.base_version_id = payload.base_version_id
        JOIN push_evaluator_template_definitions definition
          ON definition.evaluator_code = payload.evaluator_code
         AND definition.current_version_id = payload.successor_version_id
         AND definition.production_version_id = payload.successor_version_id
        WHERE char_length(version.compiled_prompt) <= 4000
          AND octet_length(version.compiled_prompt) <= 16384
          AND version.compiled_prompt LIKE '%Собрали творожные глазированные десерты для уютного вечера%получает 1%'
          AND version.compiled_prompt LIKE '%Score=0 допустим только%'
          AND version.compiled_prompt LIKE '%поле score должно быть последним%'
    ) THEN
        RAISE EXCEPTION 'Information-order calibrated successor failed integrity checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v649$;
