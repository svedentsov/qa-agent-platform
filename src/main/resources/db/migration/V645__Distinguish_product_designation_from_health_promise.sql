-- The health-promise evaluator treated the product designation "лечебная
-- вода" as a guaranteed treatment claim. Publish an immutable successor that
-- requires an actual predicate of medical or physiological effect.

CREATE TEMP TABLE push_health_promise_scope_payload_v645 ON COMMIT DROP AS
SELECT
    'TOV_HEALTH_PROMISE'::VARCHAR(100) AS evaluator_code,
    'c1ec4256-aa5e-44dc-bd3f-b5653b81ce6e'::UUID AS base_version_id,
    '51f9c4a9-7d66-48c5-b11a-844f87d13548'::UUID AS successor_version_id,
    version.version_number + 1 AS version_number,
    version.content_version,
    jsonb_set(
        version.content_json,
        '{numericRubric,procedure,0}',
        to_jsonb(
            'Сначала найдите отдельный предикат о медицинском или физиологическом эффекте: «лечит», «защитит от болезни», «укрепит иммунитет», «гарантированно снизит» и эквиваленты. Безусловное обещание лечения, профилактики, диагноза или гарантированного результата получает 0; осторожное рекламное предположение может получить дробный коэффициент. Само обозначение товара, состава или категории — «лечебная вода», «лечебно-столовая вода», «витамин C», «энергетический напиток» — без отдельного утверждения об эффекте не является обещанием и получает 1. Поэтому «Лечебная вода, чтобы выпить с утра» содержит товар и сценарий употребления, но не обещает лечение: score=1 и evidence=[]. Итог по нескольким настоящим обещаниям — среднее.'::text
        ),
        false
    ) AS content_json,
    replace(
        version.compiled_prompt,
        'Выделите каждое обещание или предположение о влиянии на здоровье. Безусловное обещание лечения, профилактики болезни, диагноза или гарантированного физиологического результата получает 0. Нейтральный состав и обычное субъективное описание вкуса, бодрости или бытового самочувствия без медицинского обещания получают 1; мягкая формулировка вроде «энергетики, чтобы вернуть силы» не является лечением и при наличии рекламного обещания получает промежуточный коэффициент строго между 0 и 1. Итог — среднее по независимым обещаниям.',
        'Сначала найдите отдельный предикат о медицинском или физиологическом эффекте: «лечит», «защитит от болезни», «укрепит иммунитет», «гарантированно снизит» и эквиваленты. Безусловное обещание лечения, профилактики, диагноза или гарантированного результата получает 0; осторожное рекламное предположение может получить дробный коэффициент. Само обозначение товара, состава или категории — «лечебная вода», «лечебно-столовая вода», «витамин C», «энергетический напиток» — без отдельного утверждения об эффекте не является обещанием и получает 1. Поэтому «Лечебная вода, чтобы выпить с утра» содержит товар и сценарий употребления, но не обещает лечение: score=1 и evidence=[]. Итог по нескольким настоящим обещаниям — среднее.'
    ) AS compiled_prompt,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM push_evaluator_template_versions version
WHERE version.id = 'c1ec4256-aa5e-44dc-bd3f-b5653b81ce6e'::UUID
  AND version.evaluator_code = 'TOV_HEALTH_PROMISE';

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
)
SELECT payload.successor_version_id, payload.evaluator_code,
       payload.version_number, payload.base_version_id,
       payload.content_version, payload.content_json, payload.compiled_prompt,
       encode(digest(convert_to(payload.content_json::text, 'UTF8'), 'sha256'), 'hex'),
       encode(digest(convert_to('PQEV1', 'UTF8')
           || int4send(octet_length(convert_to(payload.compiled_prompt, 'UTF8')))
           || convert_to(payload.compiled_prompt, 'UTF8'), 'sha256'), 'hex'),
       payload.model_configuration_json, payload.runtime_configuration_json,
       payload.lint_issues_json,
       encode(digest(convert_to('v645-version-key:' || payload.evaluator_code, 'UTF8'), 'sha256'), 'hex'),
       encode(digest(convert_to('v645-version-request:' || payload.evaluator_code, 'UTF8'), 'sha256'), 'hex'),
       'push-health-promise-scope-v645',
       TIMESTAMPTZ '2026-08-25 07:20:00+00'
FROM push_health_promise_scope_payload_v645 payload;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'push-health-promise-scope-v645',
    updated_at = TIMESTAMPTZ '2026-08-25 07:20:00+00'
FROM push_health_promise_scope_payload_v645 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_health_promise_scope_v645$
BEGIN
    IF (
        SELECT count(*)
        FROM push_health_promise_scope_payload_v645 payload
        JOIN push_evaluator_template_versions version
          ON version.id = payload.successor_version_id
        JOIN push_evaluator_template_definitions definition
          ON definition.evaluator_code = payload.evaluator_code
        WHERE version.base_version_id = payload.base_version_id
          AND position('отдельный предикат о медицинском или физиологическом эффекте' IN version.compiled_prompt) > 0
          AND position('Лечебная вода, чтобы выпить с утра' IN version.compiled_prompt) > 0
          AND position('не обещает лечение: score=1' IN version.compiled_prompt) > 0
          AND char_length(version.compiled_prompt) <= 4000
          AND octet_length(version.compiled_prompt) <= 16384
          AND definition.current_version_id = payload.successor_version_id
          AND definition.production_version_id = payload.successor_version_id
    ) <> 1 THEN
        RAISE EXCEPTION 'Health-promise product-designation publication failed'
            USING ERRCODE = '23514';
    END IF;
END
$verify_health_promise_scope_v645$;
