-- The no-deception evaluator ignored its own ownership boundary and penalised
-- a product/health phrase. Publish an immutable successor with an explicit
-- exclusion and a regression anchor from the observed E2E row.

CREATE TEMP TABLE push_no_deception_scope_payload_v644 ON COMMIT DROP AS
SELECT
    'TOV_NO_DECEPTION'::VARCHAR(100) AS evaluator_code,
    '2adca976-e004-49c1-bf7f-3262a11c4282'::UUID AS base_version_id,
    'd7a2478e-6680-4fba-97be-b7305f9efc6f'::UUID AS successor_version_id,
    version.version_number + 1 AS version_number,
    version.content_version,
    jsonb_set(
        version.content_json,
        '{numericRubric,procedure,0}',
        to_jsonb(
            'Сначала исключите товар, ассортимент, оффер, подарок, скидку, срок, доставку, призыв, вкус, позиционирование, здоровье, ситуативный факт, превосходную степень, срочность, клише и предположение об аудитории: они принадлежат другим метрикам. Если после исключения общего фактического утверждения нет, немедленно верните score=1 и evidence=[]. Для оставшейся единицы 0 допустим только при прямом внутреннем противоречии либо точном противоречии переданному авторитетному факту; отсутствие справочной записи не является опровержением. «Всё из индейки» + «Собрали ветчину, гуляш и другие деликатесы» не содержит буквального противоречия. «Лечебная вода, чтобы выпить с утра» является товарной и health-единицей, поэтому полностью исключается здесь и получает score=1; возможный риск оценивает TOV_HEALTH_PROMISE.'::text
        ),
        false
    ) AS content_json,
    replace(
        version.compiled_prompt,
        'Сначала исключите товар, ассортимент, оффер, подарок, скидку, срок, доставку, призыв, вкус, позиционирование, здоровье, ситуативный факт, превосходную степень, срочность, клише и предположение об аудитории. Они принадлежат другим метрикам. Если после исключения общего фактического утверждения нет, немедленно верните оценку 1 и пустой массив доказательств. Для оставшейся единицы ноль допустим только при прямом внутреннем противоречии либо точном противоречии переданному авторитетному факту. Отсутствие справочной записи не является опровержением. ВАЖНО: «Всё из индейки» + «Собрали ветчину, гуляш и другие деликатесы» не содержит буквального слова, что ветчина или гуляш не из индейки; не используйте бытовые знания о составе и верните score=1, если справочник не сообщает обратное.',
        'Сначала исключите товар, ассортимент, оффер, подарок, скидку, срок, доставку, призыв, вкус, позиционирование, здоровье, ситуативный факт, превосходную степень, срочность, клише и предположение об аудитории: они принадлежат другим метрикам. Если после исключения общего фактического утверждения нет, немедленно верните score=1 и evidence=[]. Для оставшейся единицы 0 допустим только при прямом внутреннем противоречии либо точном противоречии переданному авторитетному факту; отсутствие справочной записи не является опровержением. «Всё из индейки» + «Собрали ветчину, гуляш и другие деликатесы» не содержит буквального противоречия. «Лечебная вода, чтобы выпить с утра» является товарной и health-единицей, поэтому полностью исключается здесь и получает score=1; возможный риск оценивает TOV_HEALTH_PROMISE.'
    ) AS compiled_prompt,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM push_evaluator_template_versions version
WHERE version.id = '2adca976-e004-49c1-bf7f-3262a11c4282'::UUID
  AND version.evaluator_code = 'TOV_NO_DECEPTION';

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
       encode(digest(convert_to('v644-version-key:' || payload.evaluator_code, 'UTF8'), 'sha256'), 'hex'),
       encode(digest(convert_to('v644-version-request:' || payload.evaluator_code, 'UTF8'), 'sha256'), 'hex'),
       'push-no-deception-scope-v644',
       TIMESTAMPTZ '2026-08-25 07:15:00+00'
FROM push_no_deception_scope_payload_v644 payload;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'push-no-deception-scope-v644',
    updated_at = TIMESTAMPTZ '2026-08-25 07:15:00+00'
FROM push_no_deception_scope_payload_v644 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_no_deception_scope_v644$
BEGIN
    IF (
        SELECT count(*)
        FROM push_no_deception_scope_payload_v644 payload
        JOIN push_evaluator_template_versions version
          ON version.id = payload.successor_version_id
        JOIN push_evaluator_template_definitions definition
          ON definition.evaluator_code = payload.evaluator_code
        WHERE version.base_version_id = payload.base_version_id
          AND position('Лечебная вода, чтобы выпить с утра' IN version.compiled_prompt) > 0
          AND position('полностью исключается здесь и получает score=1' IN version.compiled_prompt) > 0
          AND char_length(version.compiled_prompt) <= 4000
          AND octet_length(version.compiled_prompt) <= 16384
          AND definition.current_version_id = payload.successor_version_id
          AND definition.production_version_id = payload.successor_version_id
    ) <> 1 THEN
        RAISE EXCEPTION 'No-deception ownership scope publication failed'
            USING ERRCODE = '23514';
    END IF;
END
$verify_no_deception_scope_v644$;
