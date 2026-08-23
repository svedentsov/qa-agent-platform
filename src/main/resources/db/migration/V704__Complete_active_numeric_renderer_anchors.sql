-- Numeric successors introduced by V693/V697/V700-V702 declared the v2
-- renderer but omitted its mandatory score-anchor template. Execution used
-- the already compiled prompt, so calibrated prompts remain byte-identical;
-- only catalog rendering metadata is completed through immutable successors.

LOCK TABLE push_evaluator_template_definitions
    IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE renderer_anchor_base_v704 ON COMMIT DROP AS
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
  AND version.content_json #>>
      '{rendererConfiguration,configurationVersion}'
      = 'push-evaluator-template-renderer-configuration-v2'
  AND coalesce(length(version.content_json #>>
      '{rendererConfiguration,anchorTemplate}'), 0) = 0;

DO $guard_v704$
DECLARE
    invalid_active_count integer;
BEGIN
    SELECT count(*)
      INTO invalid_active_count
      FROM push_evaluator_template_definitions definition
      JOIN push_evaluator_template_versions version
        ON version.id = definition.production_version_id
     WHERE definition.lifecycle_state = 'ACTIVE'
       AND version.content_json #>>
           '{rendererConfiguration,configurationVersion}'
           = 'push-evaluator-template-renderer-configuration-v2'
       AND coalesce(length(version.content_json #>>
           '{rendererConfiguration,anchorTemplate}'), 0) = 0;

    IF invalid_active_count <> 12
       OR (SELECT count(*) FROM renderer_anchor_base_v704) <> 12
       OR EXISTS (
            SELECT 1
              FROM renderer_anchor_base_v704
             WHERE evaluator_code <> ALL (ARRAY[
                 'INSIGHT_RUSSIAN_AGREEMENT',
                 'INSIGHT_RUSSIAN_COLLOCATION',
                 'INSIGHT_RUSSIAN_GOVERNMENT',
                 'INSIGHT_RUSSIAN_ORTHOGRAPHY',
                 'INSIGHT_RUSSIAN_SYNTAX',
                 'TOV_INSIGHT_UTILIZATION',
                 'TOV_PRODUCT_SCENARIO_FIT',
                 'TOV_RUSSIAN_AGREEMENT',
                 'TOV_RUSSIAN_COLLOCATION',
                 'TOV_RUSSIAN_GOVERNMENT',
                 'TOV_RUSSIAN_ORTHOGRAPHY',
                 'TOV_RUSSIAN_SYNTAX'
             ]::varchar[])
       ) THEN
        RAISE EXCEPTION 'Unexpected active numeric renderer anchor gap before V704'
            USING ERRCODE = '23514';
    END IF;
END
$guard_v704$;

CREATE TEMP TABLE renderer_anchor_successor_v704 ON COMMIT DROP AS
SELECT
    source.*,
    gen_random_uuid() AS successor_version_id,
    jsonb_set(
        jsonb_set(
            source.content_json,
            '{rendererConfiguration,anchorTemplate}',
            to_jsonb('{{value}} — {{label}}: {{description}}'::text),
            true
        ),
        '{sourceTrace,sourceClauseIds}',
        coalesce(source.content_json #> '{sourceTrace,sourceClauseIds}', '[]'::jsonb)
            || jsonb_build_array('SAMOKAT-20260827-RENDERER-ANCHORS-V704'),
        true
    ) AS successor_content_json
FROM renderer_anchor_base_v704 source;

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
        digest(convert_to('v704:' || successor_version_id::text, 'UTF8'), 'sha256'),
        'hex'
    ),
    encode(
        digest(
            convert_to('v704-request:' || successor_version_id::text, 'UTF8'),
            'sha256'
        ),
        'hex'
    ),
    'renderer-anchors-v704',
    statement_timestamp()
FROM renderer_anchor_successor_v704;

UPDATE push_evaluator_template_definitions definition
SET current_version_id = source.successor_version_id,
    production_version_id = source.successor_version_id,
    definition_revision = definition.definition_revision + 1,
    updated_by = 'renderer-anchors-v704',
    updated_at = statement_timestamp()
FROM renderer_anchor_successor_v704 source
WHERE definition.evaluator_code = source.evaluator_code
  AND definition.current_version_id = source.base_version_id
  AND definition.production_version_id = source.base_version_id;

DO $verify_v704$
DECLARE
    remaining_invalid_count integer;
BEGIN
    SELECT count(*)
      INTO remaining_invalid_count
      FROM push_evaluator_template_definitions definition
      JOIN push_evaluator_template_versions version
        ON version.id = definition.production_version_id
     WHERE definition.lifecycle_state = 'ACTIVE'
       AND version.content_json #>>
           '{rendererConfiguration,configurationVersion}'
           = 'push-evaluator-template-renderer-configuration-v2'
       AND coalesce(length(version.content_json #>>
           '{rendererConfiguration,anchorTemplate}'), 0) = 0;

    IF remaining_invalid_count <> 0
       OR (SELECT count(*) FROM renderer_anchor_successor_v704) <> 12
       OR EXISTS (
            SELECT 1
              FROM renderer_anchor_successor_v704 source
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
                    digest(
                        convert_to(version.content_json::text, 'UTF8'),
                        'sha256'
                    ),
                    'hex'
                )
                OR version.content_json #>>
                    '{rendererConfiguration,anchorTemplate}'
                    <> '{{value}} — {{label}}: {{description}}'
                OR NOT (version.content_json #> '{sourceTrace,sourceClauseIds}')
                    ? 'SAMOKAT-20260827-RENDERER-ANCHORS-V704'
       ) THEN
        RAISE EXCEPTION 'Active numeric renderer anchor repair failed V704 checks'
            USING ERRCODE = '23514';
    END IF;
END
$verify_v704$;
