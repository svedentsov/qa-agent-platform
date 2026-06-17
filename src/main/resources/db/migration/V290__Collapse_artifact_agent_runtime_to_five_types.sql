CREATE TEMP TABLE artifact_type_runtime_seed (
    artifact_type_key VARCHAR(80) PRIMARY KEY,
    fallback_name VARCHAR(255) NOT NULL,
    fallback_description TEXT NOT NULL,
    source_template_keys TEXT[] NOT NULL
) ON COMMIT DROP;

INSERT INTO artifact_type_runtime_seed (
    artifact_type_key,
    fallback_name,
    fallback_description,
    source_template_keys
) VALUES
    ('requirements', 'Requirements', 'Extract requirements from the source document.', ARRAY['requirements-page']),
    ('business-rules', 'Business rules', 'Extract business rules, conflicts and duplicates from the source document.', ARRAY['rule-classification-page', 'deduplication-page']),
    ('processes', 'Processes', 'Extract business processes, steps and events from the source document.', ARRAY['processes-page', 'integration-flows-page']),
    ('api-integrations', 'API and integrations', 'Extract APIs, integrations, contracts and dependencies from the source document.', ARRAY['api-page', 'data-contracts-page']),
    ('data-model', 'Data model', 'Extract entities, tables, sections and test data from the source document.', ARRAY['domain-entities-page', 'table-description-page']);

CREATE TEMP TABLE artifact_type_runtime_source ON COMMIT DROP AS
SELECT
    seed.artifact_type_key,
    source_template.id AS source_template_id
FROM artifact_type_runtime_seed seed
LEFT JOIN LATERAL (
    SELECT candidate.*
    FROM agent_templates candidate
    WHERE candidate.scope_type = 'GLOBAL'
      AND candidate.key = ANY(seed.source_template_keys)
    ORDER BY array_position(seed.source_template_keys, candidate.key), candidate.updated_at DESC
    LIMIT 1
) source_template ON TRUE;

INSERT INTO agent_templates (
    key,
    name,
    description,
    artifact_type,
    input_policy_json,
    artifact_contract_id,
    review_policy_json,
    publish_policy_json,
    enabled,
    scope_type,
    created_by
)
SELECT
    seed.artifact_type_key,
    COALESCE(NULLIF(definition.display_name, ''), seed.fallback_name),
    COALESCE(NULLIF(definition.description, ''), NULLIF(source_template.description, ''), seed.fallback_description),
    seed.artifact_type_key,
    jsonb_build_object(
        'scope', 'source-document',
        'artifactTypeKey', seed.artifact_type_key,
        'sourceTypes', jsonb_build_array('PAGE', 'FILE'),
        'useDecomposition', true,
        'skipDecomposition', false,
        'artifactGeneration', COALESCE(
            source_template.input_policy_json -> 'artifactGeneration',
            jsonb_build_object('maxSourceChars', 24000, 'maxFragments', 8, 'maxOutputTokens', 4096)
        )
    ) || COALESCE(definition.source_policy_json, '{}'::jsonb),
    COALESCE(definition.default_contract_id, source_template.artifact_contract_id),
    COALESCE(source_template.review_policy_json, '{}'::jsonb),
    COALESCE(source_template.publish_policy_json, '{}'::jsonb),
    TRUE,
    'GLOBAL',
    'system'
FROM artifact_type_runtime_seed seed
LEFT JOIN artifact_type_definitions definition
    ON definition.artifact_type_key = seed.artifact_type_key
LEFT JOIN artifact_type_runtime_source runtime_source
    ON runtime_source.artifact_type_key = seed.artifact_type_key
LEFT JOIN agent_templates source_template
    ON source_template.id = runtime_source.source_template_id
ON CONFLICT DO NOTHING;

UPDATE agent_templates target
SET
    name = COALESCE(NULLIF(definition.display_name, ''), seed.fallback_name),
    description = COALESCE(NULLIF(definition.description, ''), NULLIF(source_template.description, ''), seed.fallback_description),
    artifact_type = seed.artifact_type_key,
    input_policy_json = jsonb_build_object(
        'scope', 'source-document',
        'artifactTypeKey', seed.artifact_type_key,
        'sourceTypes', jsonb_build_array('PAGE', 'FILE'),
        'useDecomposition', true,
        'skipDecomposition', false,
        'artifactGeneration', COALESCE(
            source_template.input_policy_json -> 'artifactGeneration',
            jsonb_build_object('maxSourceChars', 24000, 'maxFragments', 8, 'maxOutputTokens', 4096)
        )
    ) || COALESCE(definition.source_policy_json, '{}'::jsonb),
    artifact_contract_id = COALESCE(definition.default_contract_id, source_template.artifact_contract_id, target.artifact_contract_id),
    review_policy_json = COALESCE(source_template.review_policy_json, target.review_policy_json, '{}'::jsonb),
    publish_policy_json = COALESCE(source_template.publish_policy_json, target.publish_policy_json, '{}'::jsonb),
    enabled = TRUE,
    updated_at = CURRENT_TIMESTAMP
FROM artifact_type_runtime_seed seed
LEFT JOIN artifact_type_definitions definition
    ON definition.artifact_type_key = seed.artifact_type_key
LEFT JOIN artifact_type_runtime_source runtime_source
    ON runtime_source.artifact_type_key = seed.artifact_type_key
LEFT JOIN agent_templates source_template
    ON source_template.id = runtime_source.source_template_id
WHERE target.scope_type = 'GLOBAL'
  AND target.key = seed.artifact_type_key;

DELETE FROM agent_template_skills link
USING agent_templates public_template, artifact_type_runtime_seed seed
WHERE link.template_id = public_template.id
  AND public_template.scope_type = 'GLOBAL'
  AND public_template.key = seed.artifact_type_key;

INSERT INTO agent_template_skills (
    template_id,
    skill_id,
    skill_version_id,
    sort_order,
    enabled
)
SELECT
    public_template.id,
    source_link.skill_id,
    source_link.skill_version_id,
    source_link.sort_order,
    source_link.enabled
FROM artifact_type_runtime_seed seed
JOIN agent_templates public_template
    ON public_template.scope_type = 'GLOBAL'
   AND public_template.key = seed.artifact_type_key
JOIN artifact_type_runtime_source runtime_source
    ON runtime_source.artifact_type_key = seed.artifact_type_key
JOIN agent_template_skills source_link
    ON source_link.template_id = runtime_source.source_template_id
   AND source_link.enabled = TRUE
ON CONFLICT (template_id, skill_id) DO UPDATE
SET skill_version_id = EXCLUDED.skill_version_id,
    sort_order = EXCLUDED.sort_order,
    enabled = EXCLUDED.enabled;

DELETE FROM agent_template_validators link
USING agent_templates public_template, artifact_type_runtime_seed seed
WHERE link.template_id = public_template.id
  AND public_template.scope_type = 'GLOBAL'
  AND public_template.key = seed.artifact_type_key;

INSERT INTO agent_template_validators (
    template_id,
    validator_id,
    sort_order,
    enabled
)
SELECT
    public_template.id,
    source_link.validator_id,
    source_link.sort_order,
    source_link.enabled
FROM artifact_type_runtime_seed seed
JOIN agent_templates public_template
    ON public_template.scope_type = 'GLOBAL'
   AND public_template.key = seed.artifact_type_key
JOIN artifact_type_runtime_source runtime_source
    ON runtime_source.artifact_type_key = seed.artifact_type_key
JOIN agent_template_validators source_link
    ON source_link.template_id = runtime_source.source_template_id
   AND source_link.enabled = TRUE
ON CONFLICT (template_id, validator_id) DO UPDATE
SET sort_order = EXCLUDED.sort_order,
    enabled = EXCLUDED.enabled;

UPDATE agent_templates old_template
SET
    enabled = FALSE,
    updated_at = CURRENT_TIMESTAMP
WHERE old_template.scope_type = 'GLOBAL'
  AND old_template.key NOT IN (SELECT artifact_type_key FROM artifact_type_runtime_seed)
  AND (
      old_template.key IN (
          'table-description-page',
          'table-of-contents-page',
          'section-boundaries-page',
          'requirements-page',
          'processes-page',
          'integration-flows-page',
          'events-page',
          'api-page',
          'configurations-page',
          'data-contracts-page',
          'test-data-page',
          'rule-classification-page',
          'domain-entities-page',
          'dependencies-page',
          'citation-audit-page',
          'deduplication-page',
          'overlaps-page',
          'consistency-audit-page',
          'open-questions-page',
          'testability-page',
          'generation-context-page',
          'titles-page',
          'language-domain-page',
          'version-diff-page',
          'regression-impact-page',
          'review-assistant-page',
          'risk-priority-page',
          'coverage-page'
      )
      OR (old_template.key LIKE '%-page' AND upper(old_template.artifact_type) LIKE '%\_PAGE' ESCAPE '\')
  );

UPDATE artifact_type_assemblies old_assembly
SET
    enabled = FALSE,
    updated_at = CURRENT_TIMESTAMP
WHERE old_assembly.artifact_type_key NOT IN (SELECT artifact_type_key FROM artifact_type_runtime_seed);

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
    seed.artifact_type_key,
    seed.artifact_type_key,
    COALESCE(NULLIF(definition.display_name, ''), seed.fallback_name),
    COALESCE(NULLIF(definition.description, ''), public_template.description, seed.fallback_description),
    seed.artifact_type_key,
    public_template.artifact_contract_id,
    public_template.input_policy_json,
    public_template.review_policy_json,
    public_template.publish_policy_json,
    COALESCE((
        SELECT jsonb_agg(skill.key ORDER BY template_skill.sort_order ASC, skill.name ASC)
        FROM agent_template_skills template_skill
        JOIN artifact_skills skill ON skill.id = template_skill.skill_id
        WHERE template_skill.template_id = public_template.id
          AND template_skill.enabled = TRUE
    ), '[]'::jsonb),
    COALESCE((
        SELECT jsonb_agg(validator.key ORDER BY template_validator.sort_order ASC, validator.name ASC)
        FROM agent_template_validators template_validator
        JOIN artifact_validators validator ON validator.id = template_validator.validator_id
        WHERE template_validator.template_id = public_template.id
          AND template_validator.enabled = TRUE
    ), '[]'::jsonb),
    TRUE,
    'GLOBAL',
    NULL,
    NULL,
    public_template.id,
    jsonb_build_object('source', 'V290__Collapse_artifact_agent_runtime_to_five_types'),
    'system'
FROM artifact_type_runtime_seed seed
JOIN agent_templates public_template
    ON public_template.scope_type = 'GLOBAL'
   AND public_template.key = seed.artifact_type_key
LEFT JOIN artifact_type_definitions definition
    ON definition.artifact_type_key = seed.artifact_type_key
ON CONFLICT (artifact_type_key) DO UPDATE SET
    key = EXCLUDED.key,
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    artifact_type = EXCLUDED.artifact_type,
    artifact_contract_id = EXCLUDED.artifact_contract_id,
    input_policy_json = EXCLUDED.input_policy_json,
    review_policy_json = EXCLUDED.review_policy_json,
    publish_policy_json = EXCLUDED.publish_policy_json,
    skill_keys_json = EXCLUDED.skill_keys_json,
    validator_keys_json = EXCLUDED.validator_keys_json,
    enabled = TRUE,
    scope_type = 'GLOBAL',
    space_id = NULL,
    project_id = NULL,
    legacy_template_id = EXCLUDED.legacy_template_id,
    metadata_json = EXCLUDED.metadata_json,
    updated_at = CURRENT_TIMESTAMP;

UPDATE artifact_type_definitions definition
SET
    metadata_json = COALESCE(definition.metadata_json, '{}'::jsonb) - 'legacyArtifactTypes',
    updated_at = CURRENT_TIMESTAMP
WHERE definition.artifact_type_key IN (SELECT artifact_type_key FROM artifact_type_runtime_seed);

COMMENT ON TABLE artifact_type_assemblies IS 'Runtime configuration of the five public artifact types. legacy_template_id points to the current public runtime template for compatibility with existing schema names.';
