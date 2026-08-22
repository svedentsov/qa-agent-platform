-- INSIGHT_TITLE_DESCRIPTION_ALIGNMENT was seeded as an advisory evaluator with
-- evidenceRequired=false. V625 strengthened evidence for the three P0 push
-- checks but also copied that wording into alignment, creating a contradiction:
-- the immutable runtime allowed an empty array while the prompt required a
-- quote from unrelated push text. Publish one forward-only successor instead
-- of mutating any calibrated artifact.
CREATE TEMP TABLE push_insight_alignment_payload_v630 ON COMMIT DROP AS
SELECT
    'INSIGHT_TITLE_DESCRIPTION_ALIGNMENT'::VARCHAR(100) AS evaluator_code,
    'a6290004-0000-4000-8000-000000000004'::UUID AS base_version_id,
    'a6300004-0000-4000-8000-000000000004'::UUID AS successor_version_id,
    version.version_number + 1 AS version_number,
    version.content_version,
    jsonb_set(
        version.content_json,
        '{numericRubric,evidencePolicy}',
        to_jsonb(
            'Evidence для этой advisory-проверки не требуется: всегда верни пустой массив evidence. Цитирование insight станет отдельным source-qualified output contract.'::text
        ),
        false
    ) AS content_json,
    replace(
        version.compiled_prompt,
        'При score ниже 1 evidence содержит хотя бы одну дословную цитату только из title или description. Каждый элемент evidence имеет field, quote и occurrence; occurrence начинается с 1. Никогда не цитируй insight.',
        'Для этой advisory-проверки evidence всегда верни пустым массивом. Не цитируй insight и не подменяй его нерелевантной цитатой из push.'
    ) AS compiled_prompt,
    version.model_configuration_json,
    jsonb_set(
        version.runtime_configuration_json,
        '{output,evidenceRequired}',
        'false'::jsonb,
        false
    ) AS runtime_configuration_json,
    version.lint_issues_json
FROM push_evaluator_template_versions version
WHERE version.id = 'a6290004-0000-4000-8000-000000000004'::UUID
  AND version.evaluator_code = 'INSIGHT_TITLE_DESCRIPTION_ALIGNMENT';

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
            'v630-version-key:' || payload.evaluator_code,
            'UTF8'
        ), 'sha256'),
        'hex'
    ),
    encode(
        digest(convert_to(
            'v630-version-request:' || payload.evaluator_code,
            'UTF8'
        ), 'sha256'),
        'hex'
    ),
    'push-insight-evaluator-v630',
    TIMESTAMPTZ '2026-08-22 07:00:00+00'
FROM push_insight_alignment_payload_v630 payload;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = payload.successor_version_id,
    production_version_id = payload.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'push-insight-evaluator-v630',
    updated_at = TIMESTAMPTZ '2026-08-22 07:00:00+00'
FROM push_insight_alignment_payload_v630 payload
WHERE definition.evaluator_code = payload.evaluator_code
  AND definition.current_version_id = payload.base_version_id
  AND definition.production_version_id = payload.base_version_id;

DO $verify_advisory_insight_alignment_v630$
BEGIN
    IF (
        SELECT count(*)
        FROM push_insight_alignment_payload_v630 payload
        JOIN push_evaluator_template_versions version
          ON version.id = payload.successor_version_id
         AND version.evaluator_code = payload.evaluator_code
        JOIN push_evaluator_template_definitions definition
          ON definition.evaluator_code = payload.evaluator_code
        WHERE version.base_version_id = payload.base_version_id
          AND version.runtime_configuration_json
              #>> '{output,evidenceRequired}' = 'false'
          AND version.content_json
              #>> '{numericRubric,evidencePolicy}' LIKE
              'Evidence для этой advisory-проверки не требуется:%'
          AND position(
              'evidence всегда верни пустым массивом'
              IN version.compiled_prompt
          ) > 0
          AND position(
              'При score ниже 1 evidence содержит хотя бы одну'
              IN version.compiled_prompt
          ) = 0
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
        RAISE EXCEPTION 'Advisory insight alignment publication failed'
            USING ERRCODE = '23514';
    END IF;
END
$verify_advisory_insight_alignment_v630$;
