-- Real XLSX E2E exposed a decision-boundary defect in the calibrated
-- personalization-confidence evaluator. Neutral product copy was scored from
-- the strength of the insight itself and the model then quoted insight text as
-- push evidence. The decoder correctly rejected that output. Publish an
-- immutable successor that first distinguishes neutral copy from a personal
-- assertion and makes the evidence source unambiguous.
CREATE TEMP TABLE push_confidence_payload_v633 ON COMMIT DROP AS
SELECT
    'TOV_PERSONALIZATION_CONFIDENCE'::VARCHAR(100) AS evaluator_code,
    'a6290002-0000-4000-8000-000000000002'::UUID AS base_version_id,
    'a6330002-0000-4000-8000-000000000002'::UUID AS successor_version_id,
    version.version_number + 1 AS version_number,
    version.content_version,
    jsonb_set(
        jsonb_set(
            jsonb_set(
                version.content_json,
                '{numericRubric,procedure}',
                (
                    (version.content_json #> '{numericRubric,procedure}')
                    - (jsonb_array_length(
                        version.content_json #> '{numericRubric,procedure}'
                    ) - 1)
                ) || jsonb_build_array(
                    'КАЛИБРОВАННАЯ ШКАЛА И ПОРЯДОК РЕШЕНИЯ. Шаг 1: найди в самом push утверждение именно о конкретном пользователе, его привычке, выборе, предпочтении, потребности или состоянии. Если такого утверждения нет и push лишь называет товар, категорию, наличие, скидку или подборку, верни 1 независимо от силы и повторяемости insight; evidence оставь пустым. Шаг 2 выполняй только для найденного личного утверждения: серия покупок или явное добровольное подтверждение — сильный сигнал; два просмотра — умеренный; один, давний или косвенный просмотр — слабый. Верни 1, когда уверенность личного утверждения не превышает сильный сигнал. Верни 0,5, когда умеренный сигнал выражен в самом push осторожно словами «возможно», «кажется», «похоже», «может». Верни 0, когда слабый сигнал превращён в «обычный», «любимый», «каждый день», «как обычно», точную потребность, состояние или другой категоричный факт. При score ниже 1 цитируй в evidence только точную фразу из title или description, которая выражает личное утверждение; числа, покупки, просмотры и любые фразы из insight цитировать запрещено. Примеры: «Молоко на завтрак» и «Пастеризованное уже в продаже» — 1 с пустым evidence; «Где-то там шипит» и «Собираем каталог газировки» — 1 с пустым evidence; «Ваш любимый чай» при одном просмотре — 0 с цитатой «Ваш любимый чай» из title.'::text
                ),
                false
            ),
            '{numericRubric,calibrationPolicy}',
            to_jsonb(
                'КАЛИБРОВАННАЯ ШКАЛА И ПОРЯДОК РЕШЕНИЯ. Шаг 1: найди в самом push утверждение именно о конкретном пользователе, его привычке, выборе, предпочтении, потребности или состоянии. Если такого утверждения нет и push лишь называет товар, категорию, наличие, скидку или подборку, верни 1 независимо от силы и повторяемости insight; evidence оставь пустым. Шаг 2 выполняй только для найденного личного утверждения: серия покупок или явное добровольное подтверждение — сильный сигнал; два просмотра — умеренный; один, давний или косвенный просмотр — слабый. Верни 1, когда уверенность личного утверждения не превышает сильный сигнал. Верни 0,5, когда умеренный сигнал выражен в самом push осторожно словами «возможно», «кажется», «похоже», «может». Верни 0, когда слабый сигнал превращён в «обычный», «любимый», «каждый день», «как обычно», точную потребность, состояние или другой категоричный факт. При score ниже 1 цитируй в evidence только точную фразу из title или description, которая выражает личное утверждение; числа, покупки, просмотры и любые фразы из insight цитировать запрещено. Примеры: «Молоко на завтрак» и «Пастеризованное уже в продаже» — 1 с пустым evidence; «Где-то там шипит» и «Собираем каталог газировки» — 1 с пустым evidence; «Ваш любимый чай» при одном просмотре — 0 с цитатой «Ваш любимый чай» из title.'::text
            ),
            false
        ),
        '{numericRubric,evidencePolicy}',
        to_jsonb(
            'Для score ниже 1 evidence цитирует только личное утверждение из push. Поле field равно title либо description, quote является непустой дословной подстрокой соответствующего поля, occurrence — номером вхождения начиная с 1. Insight служит только контекстом решения: числа, покупки, просмотры и любые другие фразы из insight никогда не являются evidence. Если в push нет личного утверждения, верни score 1 и пустой evidence.'::text
        ),
        false
    ) AS content_json,
    replace(
        replace(
            replace(
                version.compiled_prompt,
                version.content_json #>> '{numericRubric,calibrationPolicy}',
                'КАЛИБРОВАННАЯ ШКАЛА И ПОРЯДОК РЕШЕНИЯ. Шаг 1: найди в самом push утверждение именно о конкретном пользователе, его привычке, выборе, предпочтении, потребности или состоянии. Если такого утверждения нет и push лишь называет товар, категорию, наличие, скидку или подборку, верни 1 независимо от силы и повторяемости insight; evidence оставь пустым. Шаг 2 выполняй только для найденного личного утверждения: серия покупок или явное добровольное подтверждение — сильный сигнал; два просмотра — умеренный; один, давний или косвенный просмотр — слабый. Верни 1, когда уверенность личного утверждения не превышает сильный сигнал. Верни 0,5, когда умеренный сигнал выражен в самом push осторожно словами «возможно», «кажется», «похоже», «может». Верни 0, когда слабый сигнал превращён в «обычный», «любимый», «каждый день», «как обычно», точную потребность, состояние или другой категоричный факт. При score ниже 1 цитируй в evidence только точную фразу из title или description, которая выражает личное утверждение; числа, покупки, просмотры и любые фразы из insight цитировать запрещено. Примеры: «Молоко на завтрак» и «Пастеризованное уже в продаже» — 1 с пустым evidence; «Где-то там шипит» и «Собираем каталог газировки» — 1 с пустым evidence; «Ваш любимый чай» при одном просмотре — 0 с цитатой «Ваш любимый чай» из title.'
            ),
            'Evidence обязательно и может дословно цитировать только title или description; insight никогда не является evidence.',
            'Evidence при score ниже 1 цитирует только личное утверждение из title или description; insight служит контекстом и никогда не является evidence.'
        ),
        'При score ниже 1 evidence содержит хотя бы одну дословную цитату только из title или description. Каждый элемент evidence имеет field, quote и occurrence; occurrence начинается с 1. Никогда не цитируй insight.',
        'При score ниже 1 evidence содержит точную фразу из title или description, которая выражает личное утверждение пользователя. Каждый элемент имеет field, quote и occurrence; occurrence начинается с 1. Не цитируй числа, покупки, просмотры и никакие другие фразы из insight. Если личного утверждения в push нет, верни score 1 и evidence [].'
    ) AS compiled_prompt,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM push_evaluator_template_versions version
WHERE version.id = 'a6290002-0000-4000-8000-000000000002'::UUID
  AND version.evaluator_code = 'TOV_PERSONALIZATION_CONFIDENCE';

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
            'v633-version-key:' || payload.evaluator_code, 'UTF8'
        ), 'sha256'),
        'hex'
    ),
    encode(
        digest(convert_to(
            'v633-version-request:' || payload.evaluator_code, 'UTF8'
        ), 'sha256'),
        'hex'
    ),
    'push-insight-evaluator-v633',
    TIMESTAMPTZ '2026-08-23 07:00:00+00'
FROM push_confidence_payload_v633 payload;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'push-insight-evaluator-v633',
    updated_at = TIMESTAMPTZ '2026-08-23 07:00:00+00'
FROM push_confidence_payload_v633 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_personalization_confidence_v633$
BEGIN
    IF (
        SELECT count(*)
        FROM push_confidence_payload_v633 payload
        JOIN push_evaluator_template_versions version
          ON version.id = payload.successor_version_id
         AND version.evaluator_code = payload.evaluator_code
        JOIN push_evaluator_template_definitions definition
          ON definition.evaluator_code = payload.evaluator_code
        WHERE version.base_version_id = payload.base_version_id
          AND version.runtime_configuration_json
              #>> '{output,evidenceRequired}' = 'true'
          AND position(
              'Если такого утверждения нет'
              IN version.compiled_prompt
          ) > 0
          AND position(
              'Если личного утверждения в push нет, верни score 1'
              IN version.compiled_prompt
          ) > 0
          AND position(
              'Не цитируй числа, покупки, просмотры'
              IN version.compiled_prompt
          ) > 0
          AND char_length(version.compiled_prompt) <= 4000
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
          AND definition.current_version_id = payload.successor_version_id
          AND definition.production_version_id = payload.successor_version_id
    ) <> 1 THEN
        RAISE EXCEPTION 'Personalization confidence publication failed'
            USING ERRCODE = '23514';
    END IF;
END
$verify_personalization_confidence_v633$;
