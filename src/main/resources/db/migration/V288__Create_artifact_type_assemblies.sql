CREATE TABLE IF NOT EXISTS artifact_type_assemblies (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    artifact_type_key VARCHAR(80) NOT NULL,
    key VARCHAR(120) NOT NULL,
    name VARCHAR(255) NOT NULL,
    description TEXT,
    artifact_type VARCHAR(120) NOT NULL,
    artifact_contract_id UUID,
    input_policy_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    review_policy_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    publish_policy_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    skill_keys_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    validator_keys_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    scope_type VARCHAR(30) NOT NULL DEFAULT 'GLOBAL',
    space_id UUID,
    project_id UUID,
    legacy_template_id UUID,
    metadata_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_by VARCHAR(255),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_artifact_type_assemblies_key
        CHECK (artifact_type_key ~ '^[a-z][a-z0-9-]*$'),
    CONSTRAINT chk_artifact_type_assemblies_scope
        CHECK (scope_type IN ('GLOBAL', 'SPACE', 'PROJECT')),
    CONSTRAINT uq_artifact_type_assemblies_type_key UNIQUE (artifact_type_key),
    CONSTRAINT uq_artifact_type_assemblies_key UNIQUE (key)
);

CREATE INDEX IF NOT EXISTS idx_artifact_type_assemblies_enabled
    ON artifact_type_assemblies(enabled, name ASC);

WITH public_types AS (
    SELECT
        definition.*,
        ARRAY(
            SELECT upper(legacy_value.value)
            FROM jsonb_array_elements_text(COALESCE(definition.metadata_json -> 'legacyArtifactTypes', '[]'::jsonb)) AS legacy_value(value)
        ) AS legacy_artifact_types
    FROM artifact_type_definitions definition
    WHERE definition.artifact_type_key IS NOT NULL
),
selected_templates AS (
    SELECT
        public_type.artifact_type_key,
        template.*
    FROM public_types public_type
    LEFT JOIN LATERAL (
        SELECT candidate.*
        FROM agent_templates candidate
        WHERE candidate.enabled = TRUE
          AND (
              upper(candidate.artifact_type) = ANY(public_type.legacy_artifact_types)
              OR upper(candidate.artifact_type) = upper(public_type.artifact_type)
          )
        ORDER BY candidate.name ASC
        LIMIT 1
    ) template ON TRUE
),
assembly_seed AS (
    SELECT
        public_type.artifact_type_key,
        public_type.artifact_type_key AS key,
        COALESCE(NULLIF(public_type.display_name, ''), public_type.artifact_type_key) AS name,
        public_type.description,
        public_type.artifact_type_key AS artifact_type,
        COALESCE(selected_template.artifact_contract_id, public_type.default_contract_id) AS artifact_contract_id,
        COALESCE(selected_template.input_policy_json, public_type.source_policy_json, '{}'::jsonb) AS input_policy_json,
        COALESCE(selected_template.review_policy_json, public_type.review_policy_json, '{}'::jsonb) AS review_policy_json,
        COALESCE(selected_template.publish_policy_json, public_type.publish_policy_json, '{}'::jsonb) AS publish_policy_json,
        COALESCE((
            SELECT jsonb_agg(skill.key ORDER BY template_skill.sort_order ASC, skill.name ASC)
            FROM agent_template_skills template_skill
            JOIN artifact_skills skill ON skill.id = template_skill.skill_id
            WHERE template_skill.template_id = selected_template.id
              AND template_skill.enabled = TRUE
        ), '[]'::jsonb) AS skill_keys_json,
        COALESCE((
            SELECT jsonb_agg(validator.key ORDER BY template_validator.sort_order ASC, validator.name ASC)
            FROM agent_template_validators template_validator
            JOIN artifact_validators validator ON validator.id = template_validator.validator_id
            WHERE template_validator.template_id = selected_template.id
              AND template_validator.enabled = TRUE
        ), '[]'::jsonb) AS validator_keys_json,
        COALESCE(selected_template.enabled, public_type.enabled, TRUE) AS enabled,
        COALESCE(selected_template.scope_type, 'GLOBAL') AS scope_type,
        selected_template.space_id,
        selected_template.project_id,
        selected_template.id AS legacy_template_id,
        jsonb_build_object(
            'source', 'V288__Create_artifact_type_assemblies',
            'legacyTemplateKey', selected_template.key,
            'legacyArtifactType', selected_template.artifact_type
        ) AS metadata_json,
        COALESCE(selected_template.created_by, public_type.created_by, 'system') AS created_by
    FROM public_types public_type
    LEFT JOIN selected_templates selected_template
        ON selected_template.artifact_type_key = public_type.artifact_type_key
)
INSERT INTO artifact_type_assemblies (
    artifact_type_key,
    key,
    name,
    description,
    artifact_type,
    artifact_contract_id,
    input_policy_json,
    review_policy_json,
    publish_policy_json,
    skill_keys_json,
    validator_keys_json,
    enabled,
    scope_type,
    space_id,
    project_id,
    legacy_template_id,
    metadata_json,
    created_by
)
SELECT
    artifact_type_key,
    key,
    name,
    description,
    artifact_type,
    artifact_contract_id,
    input_policy_json,
    review_policy_json,
    publish_policy_json,
    skill_keys_json,
    validator_keys_json,
    enabled,
    scope_type,
    space_id,
    project_id,
    legacy_template_id,
    metadata_json,
    created_by
FROM assembly_seed
ON CONFLICT (artifact_type_key) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    artifact_type = EXCLUDED.artifact_type,
    artifact_contract_id = COALESCE(artifact_type_assemblies.artifact_contract_id, EXCLUDED.artifact_contract_id),
    input_policy_json = CASE
        WHEN artifact_type_assemblies.input_policy_json = '{}'::jsonb THEN EXCLUDED.input_policy_json
        ELSE artifact_type_assemblies.input_policy_json
    END,
    skill_keys_json = CASE
        WHEN artifact_type_assemblies.skill_keys_json = '[]'::jsonb THEN EXCLUDED.skill_keys_json
        ELSE artifact_type_assemblies.skill_keys_json
    END,
    validator_keys_json = CASE
        WHEN artifact_type_assemblies.validator_keys_json = '[]'::jsonb THEN EXCLUDED.validator_keys_json
        ELSE artifact_type_assemblies.validator_keys_json
    END,
    legacy_template_id = COALESCE(artifact_type_assemblies.legacy_template_id, EXCLUDED.legacy_template_id),
    metadata_json = artifact_type_assemblies.metadata_json || EXCLUDED.metadata_json,
    updated_at = CURRENT_TIMESTAMP;

COMMENT ON TABLE artifact_type_assemblies IS 'Primary runtime assembly of a public artifact type. legacy_template_id is a temporary compatibility executor for old runs and generation code.';
