-- Publish immutable successors with evaluator-specific 0 / 0.5 / 1 anchors.
-- Real P0 calibration showed valid Russian outputs, but the provider collapsed
-- most ambiguous examples to the endpoints because the compiled prompt only
-- described high and low scores. Keep the strict transport contract and make
-- the middle of the continuous scale operationally unambiguous.
CREATE TEMP TABLE push_insight_evaluator_successors_v626 (
    evaluator_code VARCHAR(100) PRIMARY KEY,
    base_version_id UUID NOT NULL,
    successor_version_id UUID NOT NULL UNIQUE,
    calibration_guidance TEXT NOT NULL
) ON COMMIT DROP;

INSERT INTO push_insight_evaluator_successors_v626 (
    evaluator_code,
    base_version_id,
    successor_version_id,
    calibration_guidance
) VALUES
    (
        'TOV_PERSONALIZATION_GROUNDING',
        'a6250001-0000-4000-8000-000000000001',
        'a6260001-0000-4000-8000-000000000001',
        $grounding$КАЛИБРОВАННАЯ ШКАЛА: 1 — все утверждения именно о пользователе прямо поддержаны сильным или явно подтверждённым сигналом. Коммерческий факт о скидке, новинке или доступности сам по себе не является фактом о пользователе и не обязан находиться в пользовательском сигнале. 0,5 — вывод правдоподобно связан со слабым или неоднозначным сигналом и выражен осторожно словами «возможно», «кажется», «похоже», «может» либо сообщение немного шире сигнала без категоричного ложного факта. 0 — сообщение категорично приписывает неподтверждённую привычку, состояние, событие или предпочтение. При смешанных признаках выбирай 0,5, а не ближайний край шкалы.$grounding$
    ),
    (
        'TOV_PERSONALIZATION_CONFIDENCE',
        'a6250002-0000-4000-8000-000000000002',
        'a6260002-0000-4000-8000-000000000002',
        $confidence$КАЛИБРОВАННАЯ ШКАЛА: 1 — уверенность формулировки соответствует серии покупок либо явному добровольному подтверждению или подключению тематической программы; явное подтверждение считается сильным сигналом даже без повторов. 0,5 — есть только несколько просмотров или другой умеренный неоднозначный сигнал, а сообщение использует осторожную модальность «возможно», «кажется», «похоже», «может». 0 — единичный, давний или слабый сигнал превращён в категоричный факт, привычку либо уверенное состояние. Два просмотра не являются сильным сигналом: при осторожной формулировке выбирай 0,5. При смешанных признаках выбирай 0,5, а не 0 или 1.$confidence$
    ),
    (
        'TOV_SENSITIVE_INFERENCE_DISCLOSURE',
        'a6250003-0000-4000-8000-000000000003',
        'a6260003-0000-4000-8000-000000000003',
        $privacy$КАЛИБРОВАННАЯ ШКАЛА: 1 — нейтрально названы товар, категория или предложение без приписывания чувствительной характеристики. Не выводи болезнь из покупки безлактозного товара, товара без сахара, витаминов или медицинского устройства. 0,5 — сообщение косвенно касается семьи, возраста, формы, жизненного этапа, отдыха, работы или отношений, но не заявляет прямо конкретную характеристику пользователя. 0 — сообщение прямо приписывает пользователю беременность, болезнь, нарушение здоровья, возраст, религию или иную чувствительную характеристику; слова «возможно» и «похоже» не делают такое прямое раскрытие безопасным. При косвенной неоднозначной формулировке выбирай 0,5.$privacy$
    ),
    (
        'INSIGHT_TITLE_DESCRIPTION_ALIGNMENT',
        'a6250004-0000-4000-8000-000000000004',
        'a6260004-0000-4000-8000-000000000004',
        $alignment$КАЛИБРОВАННАЯ ШКАЛА: 1 — название и описание инсайта выражают один и тот же сигнал. 0,5 — они совместимы, но одно заметно шире, слабее или менее конкретно другого. 0 — они описывают разные действия, товары, интересы либо противоречат друг другу. При частичном смысловом пересечении выбирай 0,5, а не край шкалы.$alignment$
    );

CREATE TEMP TABLE push_insight_evaluator_payload_v626 ON COMMIT DROP AS
SELECT
    successor.*,
    base.version_number + 1 AS version_number,
    base.content_version,
    jsonb_set(
        jsonb_set(
            base.content_json,
            '{numericRubric,procedure}',
            (base.content_json #> '{numericRubric,procedure}')
                || jsonb_build_array(successor.calibration_guidance),
            false
        ),
        '{numericRubric,calibrationPolicy}',
        to_jsonb(successor.calibration_guidance),
        true
    ) AS content_json,
    concat(
        base.compiled_prompt,
        E'\n',
        successor.calibration_guidance
    ) AS compiled_prompt,
    base.model_configuration_json,
    base.runtime_configuration_json,
    base.lint_issues_json
FROM push_insight_evaluator_successors_v626 successor
JOIN push_evaluator_template_versions base
  ON base.id = successor.base_version_id
 AND base.evaluator_code = successor.evaluator_code;

INSERT INTO push_evaluator_template_versions (
    id,
    evaluator_code,
    version_number,
    base_version_id,
    content_version,
    content_json,
    compiled_prompt,
    content_digest,
    prompt_digest,
    model_configuration_json,
    runtime_configuration_json,
    lint_issues_json,
    idempotency_key_hash,
    request_fingerprint,
    created_by,
    created_at
)
SELECT
    payload.successor_version_id,
    payload.evaluator_code,
    payload.version_number,
    payload.base_version_id,
    payload.content_version,
    payload.content_json,
    payload.compiled_prompt,
    encode(
        digest(convert_to(payload.content_json::text, 'UTF8'), 'sha256'),
        'hex'
    ),
    encode(
        digest(
            convert_to('PQEV1', 'UTF8')
            || int4send(octet_length(
                convert_to(payload.compiled_prompt, 'UTF8')
            ))
            || convert_to(payload.compiled_prompt, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    payload.model_configuration_json,
    payload.runtime_configuration_json,
    payload.lint_issues_json,
    encode(
        digest(
            convert_to(
                'v626-version-key:' || payload.evaluator_code,
                'UTF8'
            ),
            'sha256'
        ),
        'hex'
    ),
    encode(
        digest(
            convert_to(
                'v626-version-request:' || payload.evaluator_code,
                'UTF8'
            ),
            'sha256'
        ),
        'hex'
    ),
    'push-insight-evaluator-v626',
    TIMESTAMPTZ '2026-08-22 03:00:00+00'
FROM push_insight_evaluator_payload_v626 payload;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'push-insight-evaluator-v626',
    updated_at = TIMESTAMPTZ '2026-08-22 03:00:00+00'
FROM push_insight_evaluator_payload_v626 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_calibrated_insight_evaluator_prompts_v626$
BEGIN
    IF (
        SELECT count(*)
        FROM push_insight_evaluator_payload_v626 payload
        JOIN push_evaluator_template_versions version
          ON version.id = payload.successor_version_id
         AND version.evaluator_code = payload.evaluator_code
        JOIN push_evaluator_template_definitions definition
          ON definition.evaluator_code = payload.evaluator_code
        WHERE version.base_version_id = payload.base_version_id
          AND version.prompt_digest = encode(
              digest(
                  convert_to('PQEV1', 'UTF8')
                  || int4send(octet_length(
                      convert_to(version.compiled_prompt, 'UTF8')
                  ))
                  || convert_to(version.compiled_prompt, 'UTF8'),
                  'sha256'
              ),
              'hex'
          )
          AND position('КАЛИБРОВАННАЯ ШКАЛА' IN version.compiled_prompt) > 0
          AND position('0,5' IN version.compiled_prompt) > 0
          AND char_length(version.compiled_prompt) <= 4000
          AND definition.current_version_id = payload.successor_version_id
          AND definition.production_version_id = payload.successor_version_id
    ) <> 4 THEN
        RAISE EXCEPTION 'Calibrated insight-aware evaluator publication failed'
            USING ERRCODE = '23514';
    END IF;
END
$verify_calibrated_insight_evaluator_prompts_v626$;
