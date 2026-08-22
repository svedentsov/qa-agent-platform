-- Publish immutable successors with an explicit provider-output contract.
-- The first real calibration showed that the model returned structurally valid
-- JSON but wrote every reason mostly in English, which the platform correctly
-- rejects. Keep the strict decoder and make the stored prompt unambiguous.
CREATE TEMP TABLE push_insight_evaluator_successors_v625 (
    evaluator_code VARCHAR(100) PRIMARY KEY,
    base_version_id UUID NOT NULL,
    successor_version_id UUID NOT NULL UNIQUE
) ON COMMIT DROP;

INSERT INTO push_insight_evaluator_successors_v625 (
    evaluator_code,
    base_version_id,
    successor_version_id
) VALUES
    (
        'TOV_PERSONALIZATION_GROUNDING',
        'a6240001-0000-4000-8000-000000000001',
        'a6250001-0000-4000-8000-000000000001'
    ),
    (
        'TOV_PERSONALIZATION_CONFIDENCE',
        'a6240002-0000-4000-8000-000000000002',
        'a6250002-0000-4000-8000-000000000002'
    ),
    (
        'TOV_SENSITIVE_INFERENCE_DISCLOSURE',
        'a6240003-0000-4000-8000-000000000003',
        'a6250003-0000-4000-8000-000000000003'
    ),
    (
        'INSIGHT_TITLE_DESCRIPTION_ALIGNMENT',
        'a6240004-0000-4000-8000-000000000004',
        'a6250004-0000-4000-8000-000000000004'
    );

CREATE TEMP TABLE push_insight_evaluator_payload_v625 ON COMMIT DROP AS
SELECT
    successor.*,
    base.version_number + 1 AS version_number,
    base.content_version,
    jsonb_set(
        jsonb_set(
            jsonb_set(
                base.content_json,
                '{numericRubric,reasonPolicy}',
                to_jsonb(
                    'Поле reason содержит одно-два предложения только на русском языке: минимум пять кириллических слов, без латиницы, английских слов и технических имён полей. Конкретно объясни связь сообщения с пользовательским сигналом, не копируй пример и не добавляй новые факты.'::text
                ),
                false
            ),
            '{numericRubric,evidencePolicy}',
            to_jsonb(
                'Для каждой оценки ниже 1 верни хотя бы одно доказательство. Поле field равно title либо description, quote является непустой дословной подстрокой соответствующего поля, occurrence — номером вхождения начиная с 1. Никогда не цитируй пользовательский инсайт.'::text
            ),
            false
        ),
        '{rendererConfiguration,promptTemplate}',
        to_jsonb(
            replace(
                base.content_json #>> '{rendererConfiguration,promptTemplate}',
                'Ответ — только JSON {"score": число, "reason": строка, "evidence": массив}.',
                'Ответ — только JSON {"results":[{"score":1,"reason":"Формулировка подтверждается наблюдаемым сигналом пользователя.","evidence":[]}]}. Массив results содержит ровно один элемент на один вход. Не копируй пример reason.'
            )::text
        ),
        false
    ) AS content_json,
    concat(
        E'ВАЖНЫЙ ЯЗЫКОВОЙ КОНТРАКТ: значение поля reason пиши только по-русски кириллицей. В reason запрещены латиница, английские слова и технические имена полей. Используй одно-два содержательных предложения и минимум пять кириллических слов. Любое нарушение делает ответ недействительным.\n',
        replace(
            base.compiled_prompt,
            'Верни только JSON {"score": число 0..1, "reason": строка, "evidence": массив}.',
            E'Верни только JSON {"results":[{"score":1,"reason":"Формулировка подтверждается наблюдаемым сигналом пользователя.","evidence":[]}]}. Массив results содержит ровно один элемент. Не копируй пример reason: дай собственное объяснение только на русском языке, минимум из пяти кириллических слов, без латиницы. При score ниже 1 evidence содержит хотя бы одну дословную цитату только из title или description. Каждый элемент evidence имеет field, quote и occurrence; occurrence начинается с 1. Никогда не цитируй insight.'
        )
    ) AS compiled_prompt,
    base.model_configuration_json,
    base.runtime_configuration_json,
    base.lint_issues_json
FROM push_insight_evaluator_successors_v625 successor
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
                'v625-version-key:' || payload.evaluator_code,
                'UTF8'
            ),
            'sha256'
        ),
        'hex'
    ),
    encode(
        digest(
            convert_to(
                'v625-version-request:' || payload.evaluator_code,
                'UTF8'
            ),
            'sha256'
        ),
        'hex'
    ),
    'push-insight-evaluator-v625',
    TIMESTAMPTZ '2026-08-22 02:00:00+00'
FROM push_insight_evaluator_payload_v625 payload;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'push-insight-evaluator-v625',
    updated_at = TIMESTAMPTZ '2026-08-22 02:00:00+00'
FROM push_insight_evaluator_payload_v625 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_russian_insight_evaluator_prompts_v625$
BEGIN
    IF (
        SELECT count(*)
        FROM push_insight_evaluator_payload_v625 payload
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
          AND position('"results"' IN version.compiled_prompt) > 0
          AND position('только по-русски кириллицей' IN version.compiled_prompt) > 0
          AND position('Верни только JSON {"score"' IN version.compiled_prompt) = 0
          AND char_length(version.compiled_prompt) <= 4000
          AND definition.current_version_id = payload.successor_version_id
          AND definition.production_version_id = payload.successor_version_id
    ) <> 4 THEN
        RAISE EXCEPTION 'Russian insight-aware evaluator publication failed'
            USING ERRCODE = '23514';
    END IF;
END
$verify_russian_insight_evaluator_prompts_v625$;
