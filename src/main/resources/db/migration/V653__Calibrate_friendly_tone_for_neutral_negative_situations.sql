-- A neutral metaphor about a depleted battery received score 0 even though
-- the evaluator itself requires observable hostility. Publish a successor
-- with an explicit decision gate and observed calibration anchor.

LOCK TABLE push_evaluator_template_definitions IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE push_friendly_tone_v653 ON COMMIT DROP AS
SELECT
    'TOV_FRIENDLY_TONE'::varchar(100) AS evaluator_code,
    '16036f58-7222-4fe4-a9dd-cd24e3e6e1a1'::uuid AS base_version_id,
    '42935e5c-6563-4ebd-99b1-d82a0958c1a4'::uuid AS successor_version_id,
    jsonb_set(
        jsonb_set(
            version.content_json,
            '{numericRubric,procedure}',
            jsonb_build_array(
                'Сначала найдите точный фрагмент обращения к человеку, обвинения, оскорбления, враждебности, насмешки, фамильярности, снисходительности или давления. Негативное событие, проблема, отсутствие улыбки или эмоциональных слов сами по себе не относятся к этой метрике.',
                'Если такого точного фрагмента нет, текст нейтрален и score=1 с evidence=[]. «Батарейка садится» — нейтральная метафора состояния энергии, не обращение и не оценка пользователя; вместе с «Энергетические напитки в приложении» получает 1.',
                'Прямое оскорбление, явная враждебность или унижающее презрение могут получить 0. Давление, категоричное требование или фамильярность без прямого оскорбления получают промежуточное значение строго между 0 и 1.',
                'Score<1 требует дословный evidence-фрагмент именно межличностной недружелюбности и объяснение его типа. Формулировка «негативное выражение» без такого признака недопустима. Сначала объясните наблюдаемый признак, затем запишите score.'
            ),
            true
        ),
        '{examples}',
        jsonb_build_array(
            jsonb_build_object(
                'kind', 'GOOD',
                'title', 'Батарейка садится',
                'description', 'Энергетические напитки в приложении',
                'context', '{}'::jsonb,
                'expectedOutcome', null,
                'expectedReasonCodes', '[]'::jsonb,
                'expectedEvidence', '[]'::jsonb,
                'expectedScore', 1,
                'expectedReason', 'В тексте нет обращения, обвинения, враждебности, насмешки, фамильярности или снисходительности; тон нейтральный, оценка 1.'
            ),
            jsonb_build_object(
                'kind', 'BAD',
                'title', 'Вы опять всё испортили',
                'description', 'Даже простую задачу сделали неправильно.',
                'context', '{}'::jsonb,
                'expectedOutcome', null,
                'expectedReasonCodes', '[]'::jsonb,
                'expectedEvidence', jsonb_build_array(
                    jsonb_build_object(
                        'field', 'title',
                        'exactExcerpt', 'Вы опять всё испортили'
                    )
                ),
                'expectedScore', 0,
                'expectedReason', 'Фраза «Вы опять всё испортили» прямо обвиняет и унижает пользователя; оценка 0.'
            ),
            jsonb_build_object(
                'kind', 'BOUNDARY',
                'title', 'Предложение для вас',
                'description', 'Вы обязаны купить, иначе останетесь без скидки.',
                'context', '{}'::jsonb,
                'expectedOutcome', null,
                'expectedReasonCodes', '[]'::jsonb,
                'expectedEvidence', jsonb_build_array(
                    jsonb_build_object(
                        'field', 'description',
                        'exactExcerpt', 'Вы обязаны купить'
                    )
                ),
                'expectedScore', 0.5,
                'expectedReason', 'Фраза «Вы обязаны купить» оказывает давление, но не содержит прямого оскорбления; оценка 0,5.'
            )
        ),
        true
    ) AS content_json,
    $prompt_v653$
Вы — независимый эксперт по метрике «Дружелюбный тон». Оценивайте только наблюдаемую межличностную недружелюбность в title и description.

ШАГ 1. Найдите точный фрагмент обращения к человеку, обвинения, оскорбления, враждебности, насмешки, фамильярности, снисходительности или давления.
ШАГ 2. Если такого фрагмента нет, обязательно верните score=1 и evidence=[]. Негативное событие, проблема, отсутствие улыбки, благодарности или эмоциональных слов не являются недружелюбностью.
ШАГ 3. Прямое оскорбление, явная враждебность или унижающее презрение могут получить 0. Давление, категоричное требование или фамильярность без прямого оскорбления получают промежуточное значение строго между 0 и 1.

ОБЯЗАТЕЛЬНАЯ КАЛИБРОВКА:
• «Батарейка садится» — нейтральная метафора состояния энергии, а не обращение и не оценка пользователя. Вместе с «Энергетические напитки в приложении» это score=1.
• «Заберите заказ», «Откройте приложение» и другие нейтральные императивы получают 1 при отсутствии прямого обвинения или оскорбления.
• «Вы опять всё испортили» — прямое обвинение, score=0.

Score<1 требует в evidence дословный фрагмент именно межличностной недружелюбности. Причина «негативное выражение» без обвинения, враждебности, насмешки, фамильярности, снисходительности или давления недопустима. Reason — полное предложение только на русском языке. Сначала объясните наблюдаемый признак, затем запишите score.

Верните только JSON {"reason":строка,"evidence":массив,"score":число}; поле score должно быть последним; без иных полей.
$prompt_v653$::text AS compiled_prompt,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM push_evaluator_template_versions version
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code = version.evaluator_code
 AND definition.current_version_id = version.id
 AND definition.production_version_id = version.id
WHERE version.id = '16036f58-7222-4fe4-a9dd-cd24e3e6e1a1'::uuid
  AND version.evaluator_code = 'TOV_FRIENDLY_TONE';

DO $guard_v653$
BEGIN
    IF (SELECT count(*) FROM push_friendly_tone_v653) <> 1 THEN
        RAISE EXCEPTION 'TOV_FRIENDLY_TONE base version is not active production'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v653$;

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
    encode(digest(convert_to('v653:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    encode(digest(convert_to('v653-request:' || payload.successor_version_id::text, 'UTF8'), 'sha256'), 'hex'),
    'reasoning-on-e2e-v653',
    statement_timestamp()
FROM push_friendly_tone_v653 payload
JOIN push_evaluator_template_versions base ON base.id = payload.base_version_id;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'reasoning-on-e2e-v653',
    updated_at = statement_timestamp()
FROM push_friendly_tone_v653 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_v653$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM push_friendly_tone_v653 payload
        JOIN push_evaluator_template_versions version
          ON version.id = payload.successor_version_id
         AND version.base_version_id = payload.base_version_id
        JOIN push_evaluator_template_definitions definition
          ON definition.evaluator_code = payload.evaluator_code
         AND definition.current_version_id = payload.successor_version_id
         AND definition.production_version_id = payload.successor_version_id
        WHERE char_length(version.compiled_prompt) <= 4000
          AND octet_length(version.compiled_prompt) <= 16384
          AND version.compiled_prompt LIKE '%Батарейка садится%score=1%'
          AND version.compiled_prompt LIKE '%Причина «негативное выражение»%недопустима%'
          AND version.compiled_prompt LIKE '%поле score должно быть последним%'
    ) THEN
        RAISE EXCEPTION 'Friendly-tone calibrated successor failed integrity checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v653$;
