-- Publish one immutable bundle from the best measured prompt per evaluator.
-- V628 improved grounding, while the measured V627 prompts remained better
-- for confidence and privacy. Copying the selected artifacts into fresh
-- successor versions keeps production pointers monotonic and the experiment
-- history auditable.
CREATE TEMP TABLE push_insight_evaluator_selection_v629 (
    evaluator_code VARCHAR(100) PRIMARY KEY,
    current_version_id UUID NOT NULL,
    selected_source_version_id UUID NOT NULL,
    successor_version_id UUID NOT NULL UNIQUE
) ON COMMIT DROP;

INSERT INTO push_insight_evaluator_selection_v629 VALUES
    (
        'TOV_PERSONALIZATION_GROUNDING',
        'a6280001-0000-4000-8000-000000000001',
        'a6280001-0000-4000-8000-000000000001',
        'a6290001-0000-4000-8000-000000000001'
    ),
    (
        'TOV_PERSONALIZATION_CONFIDENCE',
        'a6280002-0000-4000-8000-000000000002',
        'a6270002-0000-4000-8000-000000000002',
        'a6290002-0000-4000-8000-000000000002'
    ),
    (
        'TOV_SENSITIVE_INFERENCE_DISCLOSURE',
        'a6280003-0000-4000-8000-000000000003',
        'a6270003-0000-4000-8000-000000000003',
        'a6290003-0000-4000-8000-000000000003'
    ),
    (
        'INSIGHT_TITLE_DESCRIPTION_ALIGNMENT',
        'a6280004-0000-4000-8000-000000000004',
        'a6280004-0000-4000-8000-000000000004',
        'a6290004-0000-4000-8000-000000000004'
    );

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
)
SELECT
    selection.successor_version_id,
    selection.evaluator_code,
    current.version_number + 1,
    selection.current_version_id,
    selected.content_version,
    selected.content_json,
    selected.compiled_prompt,
    encode(
        digest(convert_to(selected.content_json::text, 'UTF8'), 'sha256'),
        'hex'
    ),
    encode(
        digest(
            convert_to('PQEV1', 'UTF8')
            || int4send(octet_length(
                convert_to(selected.compiled_prompt, 'UTF8')
            ))
            || convert_to(selected.compiled_prompt, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    selected.model_configuration_json,
    selected.runtime_configuration_json,
    selected.lint_issues_json,
    encode(
        digest(convert_to(
            'v629-version-key:' || selection.evaluator_code, 'UTF8'
        ), 'sha256'),
        'hex'
    ),
    encode(
        digest(convert_to(
            'v629-version-request:' || selection.evaluator_code, 'UTF8'
        ), 'sha256'),
        'hex'
    ),
    'push-insight-evaluator-v629',
    TIMESTAMPTZ '2026-08-22 06:00:00+00'
FROM push_insight_evaluator_selection_v629 selection
JOIN push_evaluator_template_versions current
  ON current.id = selection.current_version_id
 AND current.evaluator_code = selection.evaluator_code
JOIN push_evaluator_template_versions selected
  ON selected.id = selection.selected_source_version_id
 AND selected.evaluator_code = selection.evaluator_code;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = selection.successor_version_id,
    production_version_id = selection.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'push-insight-evaluator-v629',
    updated_at = TIMESTAMPTZ '2026-08-22 06:00:00+00'
FROM push_insight_evaluator_selection_v629 selection
WHERE definition.evaluator_code = selection.evaluator_code
  AND definition.current_version_id = selection.current_version_id
  AND definition.production_version_id = selection.current_version_id;

DO $verify_selected_insight_evaluator_bundle_v629$
BEGIN
    IF (
        SELECT count(*)
        FROM push_insight_evaluator_selection_v629 selection
        JOIN push_evaluator_template_versions selected
          ON selected.id = selection.selected_source_version_id
         AND selected.evaluator_code = selection.evaluator_code
        JOIN push_evaluator_template_versions successor
          ON successor.id = selection.successor_version_id
         AND successor.evaluator_code = selection.evaluator_code
        JOIN push_evaluator_template_definitions definition
          ON definition.evaluator_code = selection.evaluator_code
        WHERE successor.base_version_id = selection.current_version_id
          AND successor.content_json = selected.content_json
          AND successor.compiled_prompt = selected.compiled_prompt
          AND successor.prompt_digest = encode(
              digest(
                  convert_to('PQEV1', 'UTF8')
                  || int4send(octet_length(
                      convert_to(successor.compiled_prompt, 'UTF8')
                  ))
                  || convert_to(successor.compiled_prompt, 'UTF8'),
                  'sha256'
              ),
              'hex'
          )
          AND char_length(successor.compiled_prompt) <= 4000
          AND definition.current_version_id = selection.successor_version_id
          AND definition.production_version_id = selection.successor_version_id
    ) <> 4 THEN
        RAISE EXCEPTION 'Selected insight evaluator bundle publication failed'
            USING ERRCODE = '23514';
    END IF;
END
$verify_selected_insight_evaluator_bundle_v629$;
