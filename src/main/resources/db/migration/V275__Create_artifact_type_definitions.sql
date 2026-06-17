CREATE TABLE IF NOT EXISTS artifact_type_definitions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    artifact_type VARCHAR(80) NOT NULL,
    display_name VARCHAR(255) NOT NULL,
    description TEXT,
    lifecycle_status VARCHAR(30) NOT NULL DEFAULT 'DRAFT',
    default_contract_id UUID REFERENCES artifact_contracts(id) ON DELETE SET NULL,
    generation_policy_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    validation_profile_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    render_policy_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    prompt_policy_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    source_policy_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    citation_policy_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    review_policy_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    publish_policy_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    eval_policy_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    rollout_policy_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    metadata_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_by VARCHAR(255),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_artifact_type_definitions_key
        CHECK (artifact_type ~ '^[A-Z][A-Z0-9_]*$'),
    CONSTRAINT chk_artifact_type_definitions_lifecycle
        CHECK (lifecycle_status IN ('DRAFT', 'EXPERIMENTAL', 'STABLE', 'DEPRECATED', 'DISABLED'))
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_artifact_type_definitions_type
    ON artifact_type_definitions(artifact_type);

CREATE INDEX IF NOT EXISTS idx_artifact_type_definitions_lifecycle
    ON artifact_type_definitions(lifecycle_status, enabled);

WITH template_base AS (
    SELECT DISTINCT ON (template.artifact_type)
        template.id AS template_id,
        template.artifact_type,
        template.name,
        template.description,
        template.artifact_contract_id,
        template.input_policy_json,
        template.review_policy_json,
        template.publish_policy_json,
        template.enabled,
        template.updated_at,
        template.created_at
    FROM agent_templates template
    ORDER BY template.artifact_type, template.enabled DESC, template.updated_at DESC NULLS LAST, template.created_at DESC
),
contract_base AS (
    SELECT DISTINCT ON (contract.artifact_type)
        contract.artifact_type,
        contract.id,
        contract.status
    FROM artifact_contracts contract
    WHERE contract.status IN ('STABLE', 'EXPERIMENTAL')
    ORDER BY contract.artifact_type, contract.schema_version DESC
),
artifact_types AS (
    SELECT artifact_type FROM template_base
    UNION
    SELECT artifact_type FROM contract_base
),
profile_source AS (
    SELECT
        artifact_types.artifact_type,
        template_base.template_id,
        template_base.name,
        template_base.description,
        template_base.input_policy_json,
        template_base.review_policy_json,
        template_base.publish_policy_json,
        COALESCE(template_base.artifact_contract_id, contract_base.id) AS contract_id,
        COALESCE(contract_base.status, 'DRAFT') AS contract_status
    FROM artifact_types
    LEFT JOIN template_base ON template_base.artifact_type = artifact_types.artifact_type
    LEFT JOIN contract_base ON contract_base.artifact_type = artifact_types.artifact_type
)
INSERT INTO artifact_type_definitions (
    artifact_type,
    display_name,
    description,
    lifecycle_status,
    default_contract_id,
    generation_policy_json,
    validation_profile_json,
    render_policy_json,
    prompt_policy_json,
    source_policy_json,
    citation_policy_json,
    review_policy_json,
    publish_policy_json,
    eval_policy_json,
    rollout_policy_json,
    metadata_json,
    enabled,
    created_by
)
SELECT
    source.artifact_type,
    COALESCE(source.name, initcap(replace(lower(source.artifact_type), '_', ' '))),
    COALESCE(source.description, ''),
    CASE
        WHEN source.contract_status = 'STABLE' THEN 'STABLE'
        WHEN source.contract_status = 'EXPERIMENTAL' THEN 'EXPERIMENTAL'
        ELSE 'DRAFT'
    END,
    source.contract_id,
    jsonb_build_object(
        'mode', 'template-skill-chain',
        'skillKeys', COALESCE((
            SELECT jsonb_agg(skill.key ORDER BY binding.sort_order, skill.name)
            FROM agent_template_skills binding
            JOIN artifact_skills skill ON skill.id = binding.skill_id
            WHERE binding.template_id = source.template_id
              AND binding.enabled = TRUE
              AND skill.status IN ('STABLE', 'EXPERIMENTAL')
        ), '[]'::jsonb)
    ),
    jsonb_build_object(
        'mode', 'template-validator-bindings',
        'genericFirst', TRUE,
        'validatorKeys', COALESCE((
            SELECT jsonb_agg(validator.key ORDER BY binding.sort_order, validator.name)
            FROM agent_template_validators binding
            JOIN artifact_validators validator ON validator.id = binding.validator_id
            WHERE binding.template_id = source.template_id
              AND binding.enabled = TRUE
              AND validator.status IN ('STABLE', 'EXPERIMENTAL')
        ), '[]'::jsonb)
    ),
    jsonb_build_object('mode', 'contract-render-template'),
    jsonb_build_object('mode', 'skill-chain-instructions'),
    COALESCE(source.input_policy_json, '{}'::jsonb),
    jsonb_build_object(
        'required', TRUE,
        'mode', 'field-level-source-citations',
        'validatorKeys', COALESCE((
            SELECT jsonb_agg(validator.key ORDER BY binding.sort_order, validator.name)
            FROM agent_template_validators binding
            JOIN artifact_validators validator ON validator.id = binding.validator_id
            WHERE binding.template_id = source.template_id
              AND binding.enabled = TRUE
              AND validator.validator_type = 'CITATION'
              AND validator.status IN ('STABLE', 'EXPERIMENTAL')
        ), '[]'::jsonb)
    ),
    COALESCE(source.review_policy_json, '{}'::jsonb),
    COALESCE(source.publish_policy_json, '{}'::jsonb),
    jsonb_build_object('requiredBeforeDefault', FALSE, 'goldenDatasetKeys', '[]'::jsonb),
    jsonb_build_object('defaultAllowed', FALSE, 'requiresReadinessStatus', 'READY'),
    jsonb_build_object(
        'migratedFrom', 'agent_templates',
        'templateId', source.template_id,
        'migration', 'V275__Create_artifact_type_definitions'
    ),
    TRUE,
    'system'
FROM profile_source source
ON CONFLICT (artifact_type) DO NOTHING;

COMMENT ON TABLE artifact_type_definitions IS 'Config-first artifact type registry with generation, validation, rendering, prompt, source, citation, review, publish, eval and rollout policies.';
COMMENT ON COLUMN artifact_type_definitions.validation_profile_json IS 'Generic validation profile for configurable rules. Existing ArtifactXValidationRules are compatibility/migration sources, not the extension model.';
