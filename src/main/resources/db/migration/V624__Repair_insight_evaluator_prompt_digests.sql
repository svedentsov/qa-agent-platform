-- V623 stored the SHA-256 of UTF-8 prompt text, while runtime verifies the
-- versioned PQEV1 binary artifact. Evaluator versions are append-only, so this
-- migration publishes immutable successors instead of mutating history.
CREATE TEMP TABLE push_insight_evaluator_successors_v624 (
    evaluator_code VARCHAR(100) PRIMARY KEY,
    base_version_id UUID NOT NULL,
    successor_version_id UUID NOT NULL UNIQUE
) ON COMMIT DROP;

INSERT INTO push_insight_evaluator_successors_v624 (
    evaluator_code,
    base_version_id,
    successor_version_id
) VALUES
    (
        'TOV_PERSONALIZATION_GROUNDING',
        'a6230001-0000-4000-8000-000000000001',
        'a6240001-0000-4000-8000-000000000001'
    ),
    (
        'TOV_PERSONALIZATION_CONFIDENCE',
        'a6230002-0000-4000-8000-000000000002',
        'a6240002-0000-4000-8000-000000000002'
    ),
    (
        'TOV_SENSITIVE_INFERENCE_DISCLOSURE',
        'a6230003-0000-4000-8000-000000000003',
        'a6240003-0000-4000-8000-000000000003'
    ),
    (
        'INSIGHT_TITLE_DESCRIPTION_ALIGNMENT',
        'a6230004-0000-4000-8000-000000000004',
        'a6240004-0000-4000-8000-000000000004'
    );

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
    successor.successor_version_id,
    base.evaluator_code,
    base.version_number + 1,
    base.id,
    base.content_version,
    base.content_json,
    base.compiled_prompt,
    base.content_digest,
    encode(
        digest(
            convert_to('PQEV1', 'UTF8')
            || int4send(octet_length(
                convert_to(base.compiled_prompt, 'UTF8')
            ))
            || convert_to(base.compiled_prompt, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    base.model_configuration_json,
    base.runtime_configuration_json,
    base.lint_issues_json,
    encode(
        digest(
            convert_to(
                'v624-version-key:' || base.evaluator_code,
                'UTF8'
            ),
            'sha256'
        ),
        'hex'
    ),
    encode(
        digest(
            convert_to(
                'v624-version-request:' || base.evaluator_code,
                'UTF8'
            ),
            'sha256'
        ),
        'hex'
    ),
    'push-insight-evaluator-v624',
    TIMESTAMPTZ '2026-08-22 01:00:00+00'
FROM push_insight_evaluator_successors_v624 successor
JOIN push_evaluator_template_versions base
  ON base.id = successor.base_version_id
 AND base.evaluator_code = successor.evaluator_code;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = successor.successor_version_id,
    production_version_id = successor.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'push-insight-evaluator-v624',
    updated_at = TIMESTAMPTZ '2026-08-22 01:00:00+00'
FROM push_insight_evaluator_successors_v624 successor
WHERE definition.evaluator_code = successor.evaluator_code
  AND definition.current_version_id = successor.base_version_id
  AND definition.production_version_id = successor.base_version_id;

DO $verify_insight_evaluator_prompt_digests_v624$
BEGIN
    IF (
        SELECT count(*)
        FROM push_insight_evaluator_successors_v624 successor
        JOIN push_evaluator_template_versions version
          ON version.id = successor.successor_version_id
         AND version.evaluator_code = successor.evaluator_code
        JOIN push_evaluator_template_definitions definition
          ON definition.evaluator_code = successor.evaluator_code
        WHERE version.base_version_id = successor.base_version_id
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
          AND definition.current_version_id = successor.successor_version_id
          AND definition.production_version_id = successor.successor_version_id
    ) <> 4 THEN
        RAISE EXCEPTION 'Insight-aware evaluator successor publication failed'
            USING ERRCODE = '23514';
    END IF;
END
$verify_insight_evaluator_prompt_digests_v624$;
