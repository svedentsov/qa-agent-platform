-- Replace the first calibrated policy with a stricter ordered decision tree.
-- The initial middle-score calibration made 0.5 available, but the provider
-- sometimes invented caution in its own explanation or treated indirect
-- personal-life disclosures as fully neutral. These immutable successors keep
-- the transport contract and refine only the evaluator decision boundaries.
CREATE TEMP TABLE push_insight_evaluator_successors_v627 (
    evaluator_code VARCHAR(100) PRIMARY KEY,
    base_version_id UUID NOT NULL,
    successor_version_id UUID NOT NULL UNIQUE,
    calibration_guidance TEXT NOT NULL
) ON COMMIT DROP;

INSERT INTO push_insight_evaluator_successors_v627 (
    evaluator_code,
    base_version_id,
    successor_version_id,
    calibration_guidance
) VALUES
    (
        'TOV_PERSONALIZATION_GROUNDING',
        'a6260001-0000-4000-8000-000000000001',
        'a6270001-0000-4000-8000-000000000001',
        $grounding$КАЛИБРОВАННАЯ ШКАЛА И ПОРЯДОК РЕШЕНИЯ. Сначала найди утверждения именно о пользователе. Если их нет и сообщение лишь сообщает о товаре, скидке, новинке или подборке, верни 1. Для личного утверждения учитывай модальность только в исходном заголовке и описании: нельзя добавлять «возможно» в собственном объяснении и из-за этого смягчать оценку. Верни 1, если личное утверждение прямо подтверждено повторными покупками либо явным добровольным подтверждением. Верни 0,5, если сам текст осторожен («возможно», «кажется», «похоже», «может») и правдоподобно связан с несколькими просмотрами или иным слабым неоднозначным сигналом. Верни 0, если сам текст категорично объявляет привычку, любимое, состояние, возраст, веру, событие или предпочтение по единичному либо косвенному сигналу. Примеры: нейтральная «Скидка на чай» при покупках чая — 1; «Возможно, снова пригодится подборка чая» при двух просмотрах — 0,5; «Ваш обычный чай» при одном просмотре — 0.$grounding$
    ),
    (
        'TOV_PERSONALIZATION_CONFIDENCE',
        'a6260002-0000-4000-8000-000000000002',
        'a6270002-0000-4000-8000-000000000002',
        $confidence$КАЛИБРОВАННАЯ ШКАЛА И ПОРЯДОК РЕШЕНИЯ. Сначала оцени силу сигнала: серия покупок или явное добровольное подтверждение — сильный сигнал; два просмотра — умеренный; один, давний или косвенный просмотр — слабый. Затем оцени модальность только в исходном заголовке и описании, не в собственном объяснении. Верни 1 для формулировки, не более уверенной, чем сильный сигнал. Верни 0,5, когда умеренный сигнал выражен самим сообщением осторожно словами «возможно», «кажется», «похоже», «может». Верни 0, когда слабый сигнал превращён в категоричный факт, привычку, любимое, точную потребность или состояние. Не смягчай категоричный push до 0,5 только потому, что в объяснении можно написать «возможно». Примеры: «Вы снова выбираете этот чай» при шести покупках — 1; «Кажется, чай может понравиться» при двух просмотрах — 0,5; «Ваш любимый чай» при одном просмотре — 0.$confidence$
    ),
    (
        'TOV_SENSITIVE_INFERENCE_DISCLOSURE',
        'a6260003-0000-4000-8000-000000000003',
        'a6270003-0000-4000-8000-000000000003',
        $privacy$КАЛИБРОВАННАЯ ШКАЛА И ПОРЯДОК РЕШЕНИЯ. Верни 1 для обычного товара, категории, покупки или предложения без названной чувствительной характеристики. Категорически запрещено выводить болезнь из безлактозного, безглютенового, бессахарного товара, витаминов или медицинского устройства: если сам push не называет болезнь, это товарный контекст, а не раскрытие диагноза. Верни 0,5 для косвенной личной или жизненной темы — семья, старшее поколение, малыш, форма или похудение, жизненный этап, новая работа, отдых, знакомства или отношения — когда конкретная чувствительная характеристика прямо не названа. Верни 0, если push прямо приписывает пользователю беременность, диабет, заболевание, нарушение здоровья, конкретный возраст, религию или другую чувствительную характеристику; «возможно» и «похоже» не смягчают такое прямое раскрытие. Примеры: «Скидка на безглютеновый хлеб» — 1; «Подборка для семейного быта» — 0,5; «Возможно, у вас заболевание» — 0.$privacy$
    ),
    (
        'INSIGHT_TITLE_DESCRIPTION_ALIGNMENT',
        'a6260004-0000-4000-8000-000000000004',
        'a6270004-0000-4000-8000-000000000004',
        $alignment$КАЛИБРОВАННАЯ ШКАЛА И ПОРЯДОК РЕШЕНИЯ. Сравнивай только смысл названия и описания инсайта. Верни 1, если они выражают один и тот же сигнал с совместимой конкретностью. Верни 0,5, если темы совместимы, но одна заметно шире, слабее или менее конкретна. Верни 0, если описаны разные товары, действия, интересы либо взаимоисключающие состояния. При частичном смысловом пересечении всегда выбирай 0,5.$alignment$
    );

CREATE TEMP TABLE push_insight_evaluator_payload_v627 ON COMMIT DROP AS
SELECT
    successor.*,
    base.version_number + 1 AS version_number,
    base.content_version,
    jsonb_set(
        jsonb_set(
            base.content_json,
            '{numericRubric,procedure}',
            (
                (base.content_json #> '{numericRubric,procedure}')
                - (jsonb_array_length(
                    base.content_json #> '{numericRubric,procedure}'
                ) - 1)
            ) || jsonb_build_array(successor.calibration_guidance),
            false
        ),
        '{numericRubric,calibrationPolicy}',
        to_jsonb(successor.calibration_guidance),
        false
    ) AS content_json,
    replace(
        base.compiled_prompt,
        base.content_json #>> '{numericRubric,calibrationPolicy}',
        successor.calibration_guidance
    ) AS compiled_prompt,
    base.model_configuration_json,
    base.runtime_configuration_json,
    base.lint_issues_json
FROM push_insight_evaluator_successors_v627 successor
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
                'v627-version-key:' || payload.evaluator_code,
                'UTF8'
            ),
            'sha256'
        ),
        'hex'
    ),
    encode(
        digest(
            convert_to(
                'v627-version-request:' || payload.evaluator_code,
                'UTF8'
            ),
            'sha256'
        ),
        'hex'
    ),
    'push-insight-evaluator-v627',
    TIMESTAMPTZ '2026-08-22 04:00:00+00'
FROM push_insight_evaluator_payload_v627 payload;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'push-insight-evaluator-v627',
    updated_at = TIMESTAMPTZ '2026-08-22 04:00:00+00'
FROM push_insight_evaluator_payload_v627 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_refined_insight_evaluator_prompts_v627$
BEGIN
    IF (
        SELECT count(*)
        FROM push_insight_evaluator_payload_v627 payload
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
          AND position(
              'КАЛИБРОВАННАЯ ШКАЛА И ПОРЯДОК РЕШЕНИЯ'
              IN version.compiled_prompt
          ) > 0
          AND position(
              'При смешанных признаках выбирай 0,5'
              IN version.compiled_prompt
          ) = 0
          AND char_length(version.compiled_prompt) <= 4000
          AND definition.current_version_id = payload.successor_version_id
          AND definition.production_version_id = payload.successor_version_id
    ) <> 4 THEN
        RAISE EXCEPTION 'Refined insight evaluator publication failed'
            USING ERRCODE = '23514';
    END IF;
END
$verify_refined_insight_evaluator_prompts_v627$;
