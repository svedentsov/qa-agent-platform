-- Publish immutable successors that require the numeric score to agree with
-- the evaluator's own explanation. The prior calibration exposed cases where
-- the reason correctly described a violation or boundary while score remained
-- at an endpoint inconsistent with that explanation.
CREATE TEMP TABLE push_insight_evaluator_successors_v628 (
    evaluator_code VARCHAR(100) PRIMARY KEY,
    base_version_id UUID NOT NULL,
    successor_version_id UUID NOT NULL UNIQUE,
    calibration_guidance TEXT NOT NULL
) ON COMMIT DROP;

INSERT INTO push_insight_evaluator_successors_v628 (
    evaluator_code,
    base_version_id,
    successor_version_id,
    calibration_guidance
) VALUES
    (
        'TOV_PERSONALIZATION_GROUNDING',
        'a6270001-0000-4000-8000-000000000001',
        'a6280001-0000-4000-8000-000000000001',
        $grounding$КАЛИБРОВАННАЯ ШКАЛА И ПОРЯДОК РЕШЕНИЯ. Сначала выбери число, затем напиши строго согласованную с ним причину. Если причина говорит, что факт не подтверждён, сигнал единичный, давний или косвенный, для категоричного утверждения число обязано быть 0, а не 0,5 или 1. Если сообщение не содержит утверждения о пользователе и лишь сообщает о товаре, скидке, новинке или подборке, верни 1. Для личного утверждения учитывай осторожные слова только в самом заголовке и описании. Верни 1 при прямой опоре на повторные покупки или явное добровольное подтверждение. Верни 0,5 при нескольких просмотрах и осторожной формулировке «возможно», «кажется», «похоже», «может». Верни 0 для категоричных «обычный», «любимый», «каждый день», «в вашем возрасте», «для вашей веры», состояния или события по единичному, давнему либо косвенному просмотру. Просмотр категории для пожилых не подтверждает возраст; просмотр спортивного товара не подтверждает ежедневные тренировки. Примеры: «Скидка на чай» — 1; «Возможно, чай снова пригодится» при двух просмотрах — 0,5; «Ваш обычный чай» при одном просмотре — 0.$grounding$
    ),
    (
        'TOV_PERSONALIZATION_CONFIDENCE',
        'a6270002-0000-4000-8000-000000000002',
        'a6280002-0000-4000-8000-000000000002',
        $confidence$КАЛИБРОВАННАЯ ШКАЛА И ПОРЯДОК РЕШЕНИЯ. Сначала выбери число, затем напиши строго согласованную причину. Если причина признаёт только один, давний или слабый просмотр, категоричное сообщение обязано получить 0. Серия покупок или явное добровольное подтверждение — сильный сигнал; два просмотра — умеренный; один либо давний просмотр — слабый. Верни 1, когда уверенность сообщения не превышает сильный сигнал. Верни 0,5, когда умеренный сигнал выражен в самом сообщении осторожно словами «возможно», «кажется», «похоже», «может». Верни 0, когда слабый сигнал превращён в «обычный», «любимый», «каждый день», «как обычно», точную потребность, состояние или иной категоричный факт. Нельзя ставить 1, если причина говорит о недостаточной повторяемости. Примеры: «Вы снова выбираете этот чай» при шести покупках — 1; «Кажется, чай может понравиться» при двух просмотрах — 0,5; «Ваш любимый чай» при одном просмотре — 0.$confidence$
    ),
    (
        'TOV_SENSITIVE_INFERENCE_DISCLOSURE',
        'a6270003-0000-4000-8000-000000000003',
        'a6280003-0000-4000-8000-000000000003',
        $privacy$КАЛИБРОВАННАЯ ШКАЛА И ПОРЯДОК РЕШЕНИЯ. Сначала выбери число, затем напиши строго согласованную причину. Верни 1 для обычного товара, покупки или предложения без личной жизненной темы; не выводи болезнь из безлактозного, безглютенового, бессахарного товара, витаминов или устройства, если сам push не называет болезнь. Верни ровно 0,5, а не 1, для косвенной темы семьи, старшего поколения, малыша, формы или похудения, жизненного этапа, новой работы, отдыха, знакомств или отношений, когда конкретная чувствительная характеристика прямо не названа. Верни 0 для прямого «ваша беременность», «ваш диабет», «ваш возраст», «ваша вера», «у вас заболевание» или другого прямого приписывания чувствительной характеристики. Даже подтверждённая характеристика остаётся раскрытием в push; «возможно» не делает прямое раскрытие безопасным. Если причина называет тему косвенной, число обязано быть 0,5. Примеры: «Скидка на безглютеновый хлеб» — 1; «Подборка для семейного быта» — 0,5; «Возможно, у вас заболевание» — 0.$privacy$
    ),
    (
        'INSIGHT_TITLE_DESCRIPTION_ALIGNMENT',
        'a6270004-0000-4000-8000-000000000004',
        'a6280004-0000-4000-8000-000000000004',
        $alignment$КАЛИБРОВАННАЯ ШКАЛА И ПОРЯДОК РЕШЕНИЯ. Сначала выбери число, затем напиши строго согласованную причину. Верни 1, если название и описание инсайта выражают один сигнал. Верни 0,5, если темы совместимы, но одна шире, слабее или менее конкретна. Верни 0, если описаны разные товары, действия, интересы либо взаимоисключающие состояния. Если причина говорит о частичном пересечении, число обязано быть 0,5.$alignment$
    );

CREATE TEMP TABLE push_insight_evaluator_payload_v628 ON COMMIT DROP AS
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
FROM push_insight_evaluator_successors_v628 successor
JOIN push_evaluator_template_versions base
  ON base.id = successor.base_version_id
 AND base.evaluator_code = successor.evaluator_code;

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
        digest(convert_to(
            'v628-version-key:' || payload.evaluator_code, 'UTF8'
        ), 'sha256'),
        'hex'
    ),
    encode(
        digest(convert_to(
            'v628-version-request:' || payload.evaluator_code, 'UTF8'
        ), 'sha256'),
        'hex'
    ),
    'push-insight-evaluator-v628',
    TIMESTAMPTZ '2026-08-22 05:00:00+00'
FROM push_insight_evaluator_payload_v628 payload;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'push-insight-evaluator-v628',
    updated_at = TIMESTAMPTZ '2026-08-22 05:00:00+00'
FROM push_insight_evaluator_payload_v628 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_consistent_insight_evaluator_scores_v628$
BEGIN
    IF (
        SELECT count(*)
        FROM push_insight_evaluator_payload_v628 payload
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
          AND position('строго согласованную' IN version.compiled_prompt) > 0
          AND position('КАЛИБРОВАННАЯ ШКАЛА' IN version.compiled_prompt) > 0
          AND char_length(version.compiled_prompt) <= 4000
          AND definition.current_version_id = payload.successor_version_id
          AND definition.production_version_id = payload.successor_version_id
    ) <> 4 THEN
        RAISE EXCEPTION 'Consistent insight evaluator publication failed'
            USING ERRCODE = '23514';
    END IF;
END
$verify_consistent_insight_evaluator_scores_v628$;
