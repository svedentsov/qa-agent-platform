CREATE TABLE IF NOT EXISTS artifact_contracts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    artifact_type VARCHAR(80) NOT NULL,
    schema_version VARCHAR(40) NOT NULL,
    json_schema_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    render_template TEXT,
    examples_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    status VARCHAR(30) NOT NULL DEFAULT 'STABLE',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_artifact_contracts_status
        CHECK (status IN ('DRAFT', 'EXPERIMENTAL', 'STABLE', 'DEPRECATED', 'DISABLED'))
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_artifact_contracts_type_version
    ON artifact_contracts(artifact_type, schema_version);

CREATE TABLE IF NOT EXISTS artifact_skills (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    key VARCHAR(100) NOT NULL,
    name VARCHAR(255) NOT NULL,
    description TEXT NOT NULL,
    skill_type VARCHAR(40) NOT NULL,
    input_contract_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    output_contract_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    status VARCHAR(30) NOT NULL DEFAULT 'DRAFT',
    scope_type VARCHAR(20) NOT NULL DEFAULT 'GLOBAL',
    space_id UUID REFERENCES knowledge_spaces(id) ON DELETE CASCADE,
    project_id UUID,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_artifact_skills_key
        CHECK (key ~ '^[a-z][a-z0-9-]*$'),
    CONSTRAINT chk_artifact_skills_type
        CHECK (skill_type IN ('EXTRACTION', 'FORMATION', 'FORMATTING', 'DOMAIN_RULE', 'CITATION', 'PUBLISHING')),
    CONSTRAINT chk_artifact_skills_status
        CHECK (status IN ('DRAFT', 'EXPERIMENTAL', 'STABLE', 'DEPRECATED', 'DISABLED')),
    CONSTRAINT chk_artifact_skills_scope
        CHECK (scope_type IN ('GLOBAL', 'SPACE', 'PROJECT')),
    CONSTRAINT chk_artifact_skills_scope_target
        CHECK (
            (scope_type = 'GLOBAL' AND space_id IS NULL AND project_id IS NULL)
            OR (scope_type = 'SPACE' AND space_id IS NOT NULL AND project_id IS NULL)
            OR (scope_type = 'PROJECT' AND project_id IS NOT NULL)
        )
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_artifact_skills_global_key
    ON artifact_skills(key)
    WHERE scope_type = 'GLOBAL';

CREATE UNIQUE INDEX IF NOT EXISTS uq_artifact_skills_space_key
    ON artifact_skills(space_id, key)
    WHERE scope_type = 'SPACE' AND space_id IS NOT NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uq_artifact_skills_project_key
    ON artifact_skills(project_id, key)
    WHERE scope_type = 'PROJECT' AND project_id IS NOT NULL;

CREATE TABLE IF NOT EXISTS artifact_skill_versions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    skill_id UUID NOT NULL REFERENCES artifact_skills(id) ON DELETE CASCADE,
    version VARCHAR(40) NOT NULL,
    instruction TEXT NOT NULL,
    examples_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    tests_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    changelog TEXT,
    status VARCHAR(30) NOT NULL DEFAULT 'STABLE',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_artifact_skill_versions_status
        CHECK (status IN ('DRAFT', 'EXPERIMENTAL', 'STABLE', 'DEPRECATED', 'DISABLED'))
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_artifact_skill_versions_skill_version
    ON artifact_skill_versions(skill_id, version);

CREATE TABLE IF NOT EXISTS artifact_validators (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    key VARCHAR(120) NOT NULL,
    name VARCHAR(255) NOT NULL,
    description TEXT NOT NULL,
    validator_type VARCHAR(40) NOT NULL,
    severity VARCHAR(20) NOT NULL DEFAULT 'MEDIUM',
    blocking BOOLEAN NOT NULL DEFAULT FALSE,
    rule_config_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    input_contract_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    status VARCHAR(30) NOT NULL DEFAULT 'STABLE',
    scope_type VARCHAR(20) NOT NULL DEFAULT 'GLOBAL',
    space_id UUID REFERENCES knowledge_spaces(id) ON DELETE CASCADE,
    project_id UUID,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_artifact_validators_key
        CHECK (key ~ '^[a-z][a-z0-9-]*$'),
    CONSTRAINT chk_artifact_validators_type
        CHECK (validator_type IN ('SCHEMA', 'CITATION', 'COMPLETENESS', 'CONSISTENCY', 'STYLE', 'SECURITY', 'POLICY')),
    CONSTRAINT chk_artifact_validators_severity
        CHECK (severity IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    CONSTRAINT chk_artifact_validators_status
        CHECK (status IN ('DRAFT', 'EXPERIMENTAL', 'STABLE', 'DEPRECATED', 'DISABLED')),
    CONSTRAINT chk_artifact_validators_scope
        CHECK (scope_type IN ('GLOBAL', 'SPACE', 'PROJECT')),
    CONSTRAINT chk_artifact_validators_scope_target
        CHECK (
            (scope_type = 'GLOBAL' AND space_id IS NULL AND project_id IS NULL)
            OR (scope_type = 'SPACE' AND space_id IS NOT NULL AND project_id IS NULL)
            OR (scope_type = 'PROJECT' AND project_id IS NOT NULL)
        )
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_artifact_validators_global_key
    ON artifact_validators(key)
    WHERE scope_type = 'GLOBAL';

CREATE UNIQUE INDEX IF NOT EXISTS uq_artifact_validators_space_key
    ON artifact_validators(space_id, key)
    WHERE scope_type = 'SPACE' AND space_id IS NOT NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uq_artifact_validators_project_key
    ON artifact_validators(project_id, key)
    WHERE scope_type = 'PROJECT' AND project_id IS NOT NULL;

CREATE TABLE IF NOT EXISTS agent_templates (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    key VARCHAR(120) NOT NULL,
    name VARCHAR(255) NOT NULL,
    description TEXT NOT NULL,
    artifact_type VARCHAR(80) NOT NULL,
    input_policy_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    artifact_contract_id UUID REFERENCES artifact_contracts(id) ON DELETE SET NULL,
    review_policy_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    publish_policy_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    scope_type VARCHAR(20) NOT NULL DEFAULT 'GLOBAL',
    space_id UUID REFERENCES knowledge_spaces(id) ON DELETE CASCADE,
    project_id UUID,
    created_by VARCHAR(255),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_agent_templates_key
        CHECK (key ~ '^[a-z][a-z0-9-]*$'),
    CONSTRAINT chk_agent_templates_scope
        CHECK (scope_type IN ('GLOBAL', 'SPACE', 'PROJECT')),
    CONSTRAINT chk_agent_templates_scope_target
        CHECK (
            (scope_type = 'GLOBAL' AND space_id IS NULL AND project_id IS NULL)
            OR (scope_type = 'SPACE' AND space_id IS NOT NULL AND project_id IS NULL)
            OR (scope_type = 'PROJECT' AND project_id IS NOT NULL)
        )
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_agent_templates_global_key
    ON agent_templates(key)
    WHERE scope_type = 'GLOBAL';

CREATE UNIQUE INDEX IF NOT EXISTS uq_agent_templates_space_key
    ON agent_templates(space_id, key)
    WHERE scope_type = 'SPACE' AND space_id IS NOT NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uq_agent_templates_project_key
    ON agent_templates(project_id, key)
    WHERE scope_type = 'PROJECT' AND project_id IS NOT NULL;

CREATE TABLE IF NOT EXISTS agent_template_skills (
    template_id UUID NOT NULL REFERENCES agent_templates(id) ON DELETE CASCADE,
    skill_id UUID NOT NULL REFERENCES artifact_skills(id) ON DELETE CASCADE,
    skill_version_id UUID REFERENCES artifact_skill_versions(id) ON DELETE SET NULL,
    sort_order INTEGER NOT NULL DEFAULT 0,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    PRIMARY KEY (template_id, skill_id)
);

CREATE TABLE IF NOT EXISTS agent_template_validators (
    template_id UUID NOT NULL REFERENCES agent_templates(id) ON DELETE CASCADE,
    validator_id UUID NOT NULL REFERENCES artifact_validators(id) ON DELETE CASCADE,
    sort_order INTEGER NOT NULL DEFAULT 0,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    PRIMARY KEY (template_id, validator_id)
);

CREATE TABLE IF NOT EXISTS artifact_runs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    template_id UUID REFERENCES agent_templates(id) ON DELETE SET NULL,
    artifact_type VARCHAR(80) NOT NULL,
    source_refs_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    decomposition_run_ids_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    selected_fragment_ids_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    skill_snapshot_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    validator_snapshot_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    contract_snapshot_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    status VARCHAR(30) NOT NULL DEFAULT 'QUEUED',
    quality_status VARCHAR(30),
    quality_score DOUBLE PRECISION,
    token_input BIGINT NOT NULL DEFAULT 0,
    token_output BIGINT NOT NULL DEFAULT 0,
    cost_estimate NUMERIC(18, 6),
    error_message TEXT,
    started_at TIMESTAMP WITH TIME ZONE,
    completed_at TIMESTAMP WITH TIME ZONE,
    requested_by VARCHAR(255),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_artifact_runs_status
        CHECK (status IN ('QUEUED', 'RUNNING', 'PREVIEW_READY', 'NEEDS_REVIEW', 'APPROVED', 'PUBLISHED', 'FAILED', 'CANCELLED')),
    CONSTRAINT chk_artifact_runs_quality_status
        CHECK (quality_status IS NULL OR quality_status IN ('PASS', 'PASS_WITH_WARNINGS', 'REQUIRES_REVIEW', 'FAIL')),
    CONSTRAINT chk_artifact_runs_quality_score
        CHECK (quality_score IS NULL OR (quality_score >= 0.0 AND quality_score <= 1.0))
);

CREATE INDEX IF NOT EXISTS idx_artifact_runs_template_created
    ON artifact_runs(template_id, created_at DESC);

CREATE TABLE IF NOT EXISTS artifact_run_events (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id UUID NOT NULL REFERENCES artifact_runs(id) ON DELETE CASCADE,
    stage VARCHAR(80) NOT NULL,
    status VARCHAR(30) NOT NULL,
    message TEXT,
    payload_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_artifact_run_events_run_created
    ON artifact_run_events(run_id, created_at ASC);

CREATE TABLE IF NOT EXISTS artifacts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id UUID REFERENCES artifact_runs(id) ON DELETE SET NULL,
    template_id UUID REFERENCES agent_templates(id) ON DELETE SET NULL,
    artifact_type VARCHAR(80) NOT NULL,
    title VARCHAR(255) NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'DRAFT',
    payload_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    rendered_markdown TEXT,
    target_knowledge_page_id UUID REFERENCES knowledge_pages(id) ON DELETE SET NULL,
    created_by VARCHAR(255),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_artifacts_status
        CHECK (status IN ('DRAFT', 'NEEDS_REVIEW', 'APPROVED', 'PUBLISHED', 'REJECTED', 'DEPRECATED'))
);

CREATE INDEX IF NOT EXISTS idx_artifacts_run
    ON artifacts(run_id);

CREATE TABLE IF NOT EXISTS artifact_citations (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    artifact_id UUID NOT NULL REFERENCES artifacts(id) ON DELETE CASCADE,
    artifact_field_path VARCHAR(255) NOT NULL,
    source_type VARCHAR(20) NOT NULL,
    source_page_id UUID REFERENCES knowledge_pages(id) ON DELETE SET NULL,
    source_file_id UUID,
    analysis_fragment_id UUID REFERENCES knowledge_analysis_fragments(id) ON DELETE SET NULL,
    source_fragment_key VARCHAR(255),
    source_path TEXT,
    source_snippet TEXT,
    confidence DOUBLE PRECISION,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_artifact_citations_source_type
        CHECK (source_type IN ('PAGE', 'FILE', 'FRAGMENT')),
    CONSTRAINT chk_artifact_citations_confidence
        CHECK (confidence IS NULL OR (confidence >= 0.0 AND confidence <= 1.0))
);

CREATE INDEX IF NOT EXISTS idx_artifact_citations_artifact
    ON artifact_citations(artifact_id);

CREATE TABLE IF NOT EXISTS artifact_validation_results (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id UUID NOT NULL REFERENCES artifact_runs(id) ON DELETE CASCADE,
    artifact_id UUID REFERENCES artifacts(id) ON DELETE CASCADE,
    validator_key VARCHAR(120) NOT NULL,
    status VARCHAR(20) NOT NULL,
    severity VARCHAR(20) NOT NULL,
    blocking BOOLEAN NOT NULL DEFAULT FALSE,
    field_path VARCHAR(255),
    message TEXT NOT NULL,
    suggested_fix TEXT,
    evidence_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    metadata_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_artifact_validation_results_status
        CHECK (status IN ('PASS', 'WARN', 'FAIL', 'SKIPPED', 'ERROR')),
    CONSTRAINT chk_artifact_validation_results_severity
        CHECK (severity IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL'))
);

CREATE INDEX IF NOT EXISTS idx_artifact_validation_results_run
    ON artifact_validation_results(run_id);

CREATE TABLE IF NOT EXISTS artifact_reviews (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    artifact_id UUID NOT NULL REFERENCES artifacts(id) ON DELETE CASCADE,
    run_id UUID REFERENCES artifact_runs(id) ON DELETE SET NULL,
    review_status VARCHAR(30) NOT NULL,
    reviewer VARCHAR(255),
    comment TEXT,
    metadata_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_artifact_reviews_status
        CHECK (review_status IN ('PENDING', 'APPROVED', 'REJECTED', 'NEEDS_CHANGES'))
);

INSERT INTO artifact_contracts (
    artifact_type,
    schema_version,
    json_schema_json,
    render_template,
    examples_json,
    status
)
VALUES (
    'TABLE_DESCRIPTION_PAGE',
    '1.0.0',
    '{
        "required": ["tableName", "businessPurpose", "columns", "openQuestions", "sourceCitationIds"],
        "properties": {
            "tableName": {"type": "string"},
            "businessPurpose": {"type": "string"},
            "sourceSystem": {"type": "string"},
            "columns": {"type": "array"},
            "keys": {"type": "array"},
            "relations": {"type": "array"},
            "validationRules": {"type": "array"},
            "usageExamples": {"type": "array"},
            "risks": {"type": "array"},
            "openQuestions": {"type": "array"},
            "sourceCitationIds": {"type": "array"}
        }
    }'::jsonb,
    '# Description: {tableName}',
    '[]'::jsonb,
    'STABLE'
)
ON CONFLICT (artifact_type, schema_version) DO NOTHING;

INSERT INTO artifact_skills (
    key,
    name,
    description,
    skill_type,
    input_contract_json,
    output_contract_json,
    status,
    scope_type
)
VALUES
    ('table-structure-extractor', 'Table Structure Extractor', 'Extracts table names, columns, keys and constraints from knowledge fragments.', 'EXTRACTION', '{"fragmentTypes":["DATA_CONTRACT","API_CONTRACT","REQUIREMENT","REFERENCE"]}'::jsonb, '{"patchFields":["tableName","columns","keys","relations","validationRules"]}'::jsonb, 'STABLE', 'GLOBAL'),
    ('table-description-writer', 'Table Description Writer', 'Builds human-readable table and column descriptions from extracted fragments.', 'FORMATION', '{"requires":["tableName","columns"]}'::jsonb, '{"patchFields":["businessPurpose","columns.description","columns.businessMeaning"]}'::jsonb, 'STABLE', 'GLOBAL'),
    ('column-definition-normalizer', 'Column Definition Normalizer', 'Normalizes column names, types, required flags and constraints without inventing values.', 'FORMATION', '{"requires":["columns"]}'::jsonb, '{"patchFields":["columns"]}'::jsonb, 'STABLE', 'GLOBAL'),
    ('business-purpose-summarizer', 'Business Purpose Summarizer', 'Creates a concise purpose summary with citations.', 'FORMATION', '{"requires":["sourceFragments"]}'::jsonb, '{"patchFields":["businessPurpose"]}'::jsonb, 'STABLE', 'GLOBAL'),
    ('formatting-corporate-md', 'Corporate Markdown Formatter', 'Renders artifact payload into a stable markdown document.', 'FORMATTING', '{"requires":["payload"]}'::jsonb, '{"patchFields":["renderedMarkdown"]}'::jsonb, 'STABLE', 'GLOBAL'),
    ('open-question-extractor', 'Open Question Extractor', 'Promotes ambiguity and missing decisions into explicit open questions.', 'EXTRACTION', '{"requires":["sourceFragments","payload"]}'::jsonb, '{"patchFields":["openQuestions"]}'::jsonb, 'STABLE', 'GLOBAL'),
    ('source-citation-builder', 'Source Citation Builder', 'Creates field-level citations from source fragments.', 'CITATION', '{"requires":["payload","sourceFragments"]}'::jsonb, '{"patchFields":["citations"]}'::jsonb, 'STABLE', 'GLOBAL')
ON CONFLICT DO NOTHING;

INSERT INTO artifact_skill_versions (
    skill_id,
    version,
    instruction,
    examples_json,
    tests_json,
    changelog,
    status
)
SELECT
    skill.id,
    '1.0.0',
    'MVP deterministic skill seed for TABLE_DESCRIPTION_PAGE.',
    '[]'::jsonb,
    '[]'::jsonb,
    'Initial MVP seed.',
    'STABLE'
FROM artifact_skills skill
WHERE skill.key IN (
    'table-structure-extractor',
    'table-description-writer',
    'column-definition-normalizer',
    'business-purpose-summarizer',
    'formatting-corporate-md',
    'open-question-extractor',
    'source-citation-builder'
)
ON CONFLICT DO NOTHING;

INSERT INTO artifact_validators (
    key,
    name,
    description,
    validator_type,
    severity,
    blocking,
    rule_config_json,
    input_contract_json,
    status,
    scope_type
)
VALUES
    ('required-fields-validator', 'Required Fields Validator', 'Checks required artifact contract fields.', 'SCHEMA', 'HIGH', TRUE, '{"required":["tableName","businessPurpose","columns","openQuestions","sourceCitationIds"]}'::jsonb, '{"artifactType":"TABLE_DESCRIPTION_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
    ('citation-coverage-validator', 'Citation Coverage Validator', 'Checks field-level source citations for important artifact fields.', 'CITATION', 'HIGH', TRUE, '{"requiredFieldPaths":["tableName","businessPurpose","columns[].description"]}'::jsonb, '{"artifactType":"TABLE_DESCRIPTION_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
    ('no-unsupported-facts-validator', 'No Unsupported Facts Validator', 'Flags confident facts that do not have source evidence.', 'CITATION', 'CRITICAL', TRUE, '{}'::jsonb, '{"artifactType":"TABLE_DESCRIPTION_PAGE"}'::jsonb, 'EXPERIMENTAL', 'GLOBAL'),
    ('columns-completeness-validator', 'Columns Completeness Validator', 'Checks that detected columns have names and descriptions.', 'COMPLETENESS', 'HIGH', TRUE, '{}'::jsonb, '{"artifactType":"TABLE_DESCRIPTION_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
    ('open-questions-validator', 'Open Questions Validator', 'Checks that ambiguity is represented as open questions.', 'COMPLETENESS', 'MEDIUM', FALSE, '{}'::jsonb, '{"artifactType":"TABLE_DESCRIPTION_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
    ('format-contract-validator', 'Format Contract Validator', 'Checks rendered markdown structure for required sections.', 'STYLE', 'MEDIUM', FALSE, '{"requiredSections":["Purpose","Columns","Keys and relations","Constraints and rules","Usage examples","Risks","Open questions","Sources"]}'::jsonb, '{"artifactType":"TABLE_DESCRIPTION_PAGE"}'::jsonb, 'STABLE', 'GLOBAL'),
    ('duplicate-section-validator', 'Duplicate Section Validator', 'Finds duplicate sections, columns and repeated descriptions.', 'CONSISTENCY', 'MEDIUM', FALSE, '{}'::jsonb, '{"artifactType":"TABLE_DESCRIPTION_PAGE"}'::jsonb, 'EXPERIMENTAL', 'GLOBAL'),
    ('conflict-with-source-validator', 'Conflict With Source Validator', 'Flags contradictions between artifact facts and source fragments.', 'CONSISTENCY', 'CRITICAL', TRUE, '{}'::jsonb, '{"artifactType":"TABLE_DESCRIPTION_PAGE"}'::jsonb, 'EXPERIMENTAL', 'GLOBAL'),
    ('manual-edit-conflict-validator', 'Manual Edit Conflict Validator', 'Flags regeneration conflicts with manual edits.', 'CONSISTENCY', 'HIGH', TRUE, '{}'::jsonb, '{"artifactType":"TABLE_DESCRIPTION_PAGE"}'::jsonb, 'EXPERIMENTAL', 'GLOBAL'),
    ('publish-policy-validator', 'Publish Policy Validator', 'Checks approval and permission policy before publish.', 'POLICY', 'CRITICAL', TRUE, '{}'::jsonb, '{"artifactType":"TABLE_DESCRIPTION_PAGE"}'::jsonb, 'STABLE', 'GLOBAL')
ON CONFLICT DO NOTHING;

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
    'table-description-page',
    'Table Description Page',
    'Creates a cited markdown page describing a table or data structure from knowledge sources.',
    'TABLE_DESCRIPTION_PAGE',
    '{"sourceTypes":["PAGE","FILE"],"preferredFragmentTypes":["DATA_CONTRACT","API_CONTRACT","BUSINESS_RULE","REQUIREMENT","REFERENCE","OPEN_QUESTION"]}'::jsonb,
    contract.id,
    '{"requiredBeforePublish":true,"requiredForBlockingIssues":true}'::jsonb,
    '{"target":"KNOWLEDGE_PAGE","requiresApproval":true}'::jsonb,
    TRUE,
    'GLOBAL',
    'system'
FROM artifact_contracts contract
WHERE contract.artifact_type = 'TABLE_DESCRIPTION_PAGE'
  AND contract.schema_version = '1.0.0'
ON CONFLICT DO NOTHING;

INSERT INTO agent_template_skills (template_id, skill_id, skill_version_id, sort_order, enabled)
SELECT
    template.id,
    skill.id,
    version.id,
    CASE skill.key
        WHEN 'table-structure-extractor' THEN 10
        WHEN 'column-definition-normalizer' THEN 20
        WHEN 'business-purpose-summarizer' THEN 30
        WHEN 'table-description-writer' THEN 40
        WHEN 'open-question-extractor' THEN 50
        WHEN 'source-citation-builder' THEN 60
        WHEN 'formatting-corporate-md' THEN 70
        ELSE 100
    END,
    TRUE
FROM agent_templates template
JOIN artifact_skills skill ON skill.key IN (
    'table-structure-extractor',
    'table-description-writer',
    'column-definition-normalizer',
    'business-purpose-summarizer',
    'formatting-corporate-md',
    'open-question-extractor',
    'source-citation-builder'
)
LEFT JOIN artifact_skill_versions version
    ON version.skill_id = skill.id
   AND version.version = '1.0.0'
WHERE template.key = 'table-description-page'
ON CONFLICT DO NOTHING;

INSERT INTO agent_template_validators (template_id, validator_id, sort_order, enabled)
SELECT
    template.id,
    validator.id,
    CASE validator.key
        WHEN 'required-fields-validator' THEN 10
        WHEN 'citation-coverage-validator' THEN 20
        WHEN 'columns-completeness-validator' THEN 30
        WHEN 'open-questions-validator' THEN 40
        WHEN 'format-contract-validator' THEN 50
        WHEN 'publish-policy-validator' THEN 60
        ELSE 100
    END,
    validator.status IN ('STABLE', 'EXPERIMENTAL')
FROM agent_templates template
JOIN artifact_validators validator ON validator.key IN (
    'required-fields-validator',
    'citation-coverage-validator',
    'columns-completeness-validator',
    'open-questions-validator',
    'format-contract-validator',
    'publish-policy-validator'
)
WHERE template.key = 'table-description-page'
ON CONFLICT DO NOTHING;

COMMENT ON TABLE agent_templates IS 'User-facing artifact agent templates that combine sources, skills, validators and artifact contracts.';
COMMENT ON TABLE artifact_runs IS 'Concrete executions of artifact agent templates.';
COMMENT ON TABLE artifacts IS 'Generated artifact drafts and published artifact records.';
