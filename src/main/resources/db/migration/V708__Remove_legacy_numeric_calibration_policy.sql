-- Four active v3 numeric evaluators retained the former
-- numericRubric.calibrationPolicy editor metadata. It is not part of the
-- public NumericRubric contract and never participated in compiled prompt
-- execution. Preserve immutable history: create clean successors while
-- keeping the calibrated prompt bytes and digests unchanged.

LOCK TABLE push_evaluator_template_definitions
    IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE numeric_calibration_policy_base_v708 ON COMMIT DROP AS
SELECT
    definition.evaluator_code,
    version.id AS base_version_id,
    version.version_number,
    version.content_version,
    version.content_json,
    version.compiled_prompt,
    version.prompt_digest,
    version.model_configuration_json,
    version.runtime_configuration_json,
    version.lint_issues_json
FROM push_evaluator_template_definitions definition
JOIN push_evaluator_template_versions version
  ON version.id = definition.current_version_id
 AND version.id = definition.production_version_id
WHERE definition.lifecycle_state = 'ACTIVE'
  AND definition.evaluator_code = ANY (ARRAY[
      'INSIGHT_TITLE_DESCRIPTION_ALIGNMENT',
      'TOV_PERSONALIZATION_CONFIDENCE',
      'TOV_PERSONALIZATION_GROUNDING',
      'TOV_SENSITIVE_INFERENCE_DISCLOSURE'
  ]::varchar[]);

DO $guard_v708$
BEGIN
    IF (SELECT count(*) FROM numeric_calibration_policy_base_v708) <> 4
       OR EXISTS (
            SELECT 1
              FROM numeric_calibration_policy_base_v708 source
             WHERE source.content_version <>
                       'push-evaluator-template-content-v3'
                OR NOT (source.content_json #> '{numericRubric}')
                       ? 'calibrationPolicy'
                OR source.content_json ? 'sourceTrace'
       ) THEN
        RAISE EXCEPTION 'Unexpected legacy numeric calibration policy before V708'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v708$;

CREATE TEMP TABLE numeric_calibration_policy_successor_v708 ON COMMIT DROP AS
SELECT
    source.*,
    gen_random_uuid() AS successor_version_id,
    source.content_json #- '{numericRubric,calibrationPolicy}'
        AS successor_content_json
FROM numeric_calibration_policy_base_v708 source;

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
)
SELECT
    successor_version_id,
    evaluator_code,
    version_number + 1,
    base_version_id,
    content_version,
    successor_content_json,
    compiled_prompt,
    encode(
        digest(convert_to(successor_content_json::text, 'UTF8'), 'sha256'),
        'hex'
    ),
    prompt_digest,
    model_configuration_json,
    runtime_configuration_json,
    lint_issues_json,
    encode(
        digest(convert_to('v708:' || successor_version_id::text, 'UTF8'), 'sha256'),
        'hex'
    ),
    encode(
        digest(
            convert_to('v708-request:' || successor_version_id::text, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    'numeric-calibration-policy-v708',
    statement_timestamp()
FROM numeric_calibration_policy_successor_v708;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = source.successor_version_id,
    production_version_id = source.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'numeric-calibration-policy-v708',
    updated_at = statement_timestamp()
FROM numeric_calibration_policy_successor_v708 source
WHERE definition.evaluator_code = source.evaluator_code
  AND definition.current_version_id = source.base_version_id
  AND definition.production_version_id = source.base_version_id;

DO $verify_v708$
BEGIN
    IF (SELECT count(*) FROM numeric_calibration_policy_successor_v708) <> 4
       OR EXISTS (
            SELECT 1
              FROM numeric_calibration_policy_successor_v708 source
              JOIN push_evaluator_template_versions version
                ON version.id = source.successor_version_id
               AND version.base_version_id = source.base_version_id
              JOIN push_evaluator_template_definitions definition
                ON definition.evaluator_code = source.evaluator_code
               AND definition.current_version_id = source.successor_version_id
               AND definition.production_version_id = source.successor_version_id
               AND definition.lifecycle_state = 'ACTIVE'
             WHERE version.version_number <> source.version_number + 1
                OR version.compiled_prompt <> source.compiled_prompt
                OR version.prompt_digest <> source.prompt_digest
                OR version.content_digest <> encode(
                    digest(convert_to(version.content_json::text, 'UTF8'), 'sha256'),
                    'hex'
                )
                OR (version.content_json #> '{numericRubric}')
                    ? 'calibrationPolicy'
                OR version.content_json ? 'sourceTrace'
       ) THEN
        RAISE EXCEPTION 'Legacy numeric calibration policy removal failed V708 checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v708$;
