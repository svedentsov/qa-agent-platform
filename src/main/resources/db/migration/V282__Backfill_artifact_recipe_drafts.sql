CREATE TABLE IF NOT EXISTS artifact_recipe_drafts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    recipe_key VARCHAR(255) NOT NULL,
    recipe_version VARCHAR(40) NOT NULL DEFAULT 'draft',
    template_id UUID NOT NULL REFERENCES agent_templates(id) ON DELETE CASCADE,
    artifact_type VARCHAR(80) NOT NULL,
    draft_status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    origin_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    source_policy_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    generation_policy_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    validation_policy_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    review_policy_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    publish_policy_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    response_schema_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    response_schema_hash VARCHAR(128),
    schema_hash_algorithm VARCHAR(40),
    schema_check_status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    schema_check_warnings_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    cleanup_status VARCHAR(40) NOT NULL DEFAULT 'ACTIVE_COMPATIBILITY',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_artifact_recipe_drafts_status
        CHECK (draft_status IN ('ACTIVE', 'DISABLED', 'DEPRECATED')),
    CONSTRAINT chk_artifact_recipe_drafts_schema_status
        CHECK (schema_check_status IN ('PENDING', 'PASSED', 'WARNING', 'BLOCKED')),
    CONSTRAINT chk_artifact_recipe_drafts_cleanup_status
        CHECK (cleanup_status IN ('ACTIVE_COMPATIBILITY', 'READY_FOR_CLEANUP', 'CLEANUP_BLOCKED'))
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_artifact_recipe_drafts_template
    ON artifact_recipe_drafts(template_id);

CREATE UNIQUE INDEX IF NOT EXISTS uq_artifact_recipe_drafts_recipe_key
    ON artifact_recipe_drafts(recipe_key);

CREATE INDEX IF NOT EXISTS idx_artifact_recipe_drafts_artifact_type
    ON artifact_recipe_drafts(artifact_type, draft_status);

WITH enabled_templates AS (
    SELECT
        template.*,
        CASE
            WHEN template.scope_type = 'GLOBAL' THEN template.key
            WHEN template.scope_type = 'SPACE' THEN 'space:' || template.space_id::text || ':' || template.key
            WHEN template.scope_type = 'PROJECT' THEN 'project:' || template.project_id::text || ':' || template.key
            ELSE template.key
        END AS computed_recipe_key
    FROM agent_templates template
    WHERE template.enabled = TRUE
),
template_contract AS (
    SELECT
        template.id AS template_id,
        contract.id AS contract_id,
        contract.json_schema_json,
        contract.schema_version
    FROM enabled_templates template
    LEFT JOIN LATERAL (
        SELECT candidate.*
        FROM artifact_contracts candidate
        WHERE candidate.id = template.artifact_contract_id
           OR (
                template.artifact_contract_id IS NULL
                AND candidate.artifact_type = template.artifact_type
                AND candidate.status IN ('STABLE', 'EXPERIMENTAL')
           )
        ORDER BY
            CASE WHEN candidate.id = template.artifact_contract_id THEN 0 ELSE 1 END,
            candidate.schema_version DESC,
            candidate.updated_at DESC
        LIMIT 1
    ) contract ON TRUE
),
template_bindings AS (
    SELECT
        template.id AS template_id,
        COALESCE((
            SELECT jsonb_agg(skill.key ORDER BY binding.sort_order, skill.name)
            FROM agent_template_skills binding
            JOIN artifact_skills skill ON skill.id = binding.skill_id
            WHERE binding.template_id = template.id
              AND binding.enabled = TRUE
              AND skill.status IN ('STABLE', 'EXPERIMENTAL')
        ), '[]'::jsonb) AS skill_keys,
        COALESCE((
            SELECT jsonb_agg(validator.key ORDER BY binding.sort_order, validator.name)
            FROM agent_template_validators binding
            JOIN artifact_validators validator ON validator.id = binding.validator_id
            WHERE binding.template_id = template.id
              AND binding.enabled = TRUE
              AND validator.status IN ('STABLE', 'EXPERIMENTAL')
        ), '[]'::jsonb) AS validator_keys
    FROM enabled_templates template
)
INSERT INTO artifact_recipe_drafts (
    recipe_key,
    recipe_version,
    template_id,
    artifact_type,
    draft_status,
    origin_json,
    source_policy_json,
    generation_policy_json,
    validation_policy_json,
    review_policy_json,
    publish_policy_json,
    response_schema_json,
    response_schema_hash,
    schema_hash_algorithm,
    schema_check_status,
    schema_check_warnings_json,
    cleanup_status
)
SELECT
    template.computed_recipe_key,
    'draft',
    template.id,
    template.artifact_type,
    'ACTIVE',
    jsonb_build_object(
        'origin', 'legacy-backfill',
        'sourceTable', 'agent_templates',
        'migrationId', 'V282__Backfill_artifact_recipe_drafts',
        'legacy', jsonb_build_object(
            'templateId', template.id,
            'templateKey', template.key,
            'scopeType', template.scope_type,
            'spaceId', template.space_id,
            'projectId', template.project_id,
            'artifactContractId', COALESCE(template.artifact_contract_id, template_contract.contract_id),
            'schemaVersion', template_contract.schema_version,
            'skillKeys', template_bindings.skill_keys,
            'validatorKeys', template_bindings.validator_keys
        )
    ),
    COALESCE(template.input_policy_json, '{}'::jsonb),
    jsonb_build_object(
        'mode', 'template-skill-chain',
        'skillKeys', template_bindings.skill_keys
    ),
    jsonb_build_object(
        'mode', 'template-validator-bindings',
        'validatorKeys', template_bindings.validator_keys
    ),
    COALESCE(template.review_policy_json, '{}'::jsonb),
    COALESCE(template.publish_policy_json, '{}'::jsonb),
    COALESCE(template_contract.json_schema_json, '{}'::jsonb),
    CASE
        WHEN template_contract.json_schema_json IS NULL THEN NULL
        ELSE md5(template_contract.json_schema_json::text)
    END,
    CASE
        WHEN template_contract.json_schema_json IS NULL THEN NULL
        ELSE 'md5'
    END,
    CASE
        WHEN jsonb_typeof(COALESCE(template_contract.json_schema_json, '{}'::jsonb)->'properties') = 'object'
             AND jsonb_array_length(jsonb_path_query_array(COALESCE(template_contract.json_schema_json, '{}'::jsonb), '$.properties.*')) > 0
            THEN 'PASSED'
        ELSE 'BLOCKED'
    END,
    CASE
        WHEN jsonb_typeof(COALESCE(template_contract.json_schema_json, '{}'::jsonb)->'properties') = 'object'
             AND jsonb_array_length(jsonb_path_query_array(COALESCE(template_contract.json_schema_json, '{}'::jsonb), '$.properties.*')) > 0
            THEN '[]'::jsonb
        ELSE '["No strict response schema with properties was materialized during SQL backfill."]'::jsonb
    END,
    'ACTIVE_COMPATIBILITY'
FROM enabled_templates template
JOIN template_bindings ON template_bindings.template_id = template.id
LEFT JOIN template_contract ON template_contract.template_id = template.id
ON CONFLICT (template_id)
DO UPDATE SET
    recipe_key = EXCLUDED.recipe_key,
    recipe_version = EXCLUDED.recipe_version,
    artifact_type = EXCLUDED.artifact_type,
    draft_status = EXCLUDED.draft_status,
    origin_json = EXCLUDED.origin_json,
    source_policy_json = EXCLUDED.source_policy_json,
    generation_policy_json = EXCLUDED.generation_policy_json,
    validation_policy_json = EXCLUDED.validation_policy_json,
    review_policy_json = EXCLUDED.review_policy_json,
    publish_policy_json = EXCLUDED.publish_policy_json,
    response_schema_json = EXCLUDED.response_schema_json,
    response_schema_hash = EXCLUDED.response_schema_hash,
    schema_hash_algorithm = EXCLUDED.schema_hash_algorithm,
    schema_check_status = EXCLUDED.schema_check_status,
    schema_check_warnings_json = EXCLUDED.schema_check_warnings_json,
    cleanup_status = EXCLUDED.cleanup_status,
    updated_at = CURRENT_TIMESTAMP;

COMMENT ON TABLE artifact_recipe_drafts IS 'Phase 5 migration layer: materialized recipe drafts backfilled from legacy agent_templates with origin references and response schema audit state.';
COMMENT ON COLUMN artifact_recipe_drafts.origin_json IS 'Legacy origin references used for traceability, rollback and eventual cleanup after the compatibility window.';
COMMENT ON COLUMN artifact_recipe_drafts.cleanup_status IS 'Cleanup gate for legacy removal; records remain ACTIVE_COMPATIBILITY until the compatibility window is explicitly closed.';
