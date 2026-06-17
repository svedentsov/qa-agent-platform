CREATE TABLE IF NOT EXISTS artifact_type_versions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    artifact_type_key VARCHAR(80) NOT NULL,
    version VARCHAR(40) NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'DRAFT',
    lifecycle_status VARCHAR(30) NOT NULL DEFAULT 'DRAFT',
    schema_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    generation_policy_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    validation_policy_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    eval_policy_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    model_policy_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    source_snapshot_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    metadata_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_by VARCHAR(255),
    published_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_artifact_type_versions_key
        CHECK (artifact_type_key ~ '^[a-z][a-z0-9-]*$'),
    CONSTRAINT chk_artifact_type_versions_status
        CHECK (status IN ('DRAFT', 'EVALUATING', 'CANARY', 'PRODUCTION', 'DEPRECATED')),
    CONSTRAINT chk_artifact_type_versions_lifecycle
        CHECK (lifecycle_status IN ('DRAFT', 'EXPERIMENTAL', 'STABLE', 'DEPRECATED', 'DISABLED')),
    CONSTRAINT uq_artifact_type_versions_key_version
        UNIQUE (artifact_type_key, version)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_artifact_type_versions_production
    ON artifact_type_versions(artifact_type_key)
    WHERE status = 'PRODUCTION';

CREATE INDEX IF NOT EXISTS idx_artifact_type_versions_key_status
    ON artifact_type_versions(artifact_type_key, status, updated_at DESC);

INSERT INTO artifact_type_versions (
    artifact_type_key,
    version,
    status,
    lifecycle_status,
    schema_json,
    generation_policy_json,
    validation_policy_json,
    eval_policy_json,
    model_policy_json,
    source_snapshot_json,
    metadata_json,
    created_by,
    published_at
)
VALUES
    (
        'requirements',
        '1.0.0',
        'PRODUCTION',
        'STABLE',
        '{"source":"knowledge/artifact-types.json","schemaRef":"requirements"}'::jsonb,
        '{"mode":"artifact-type-assembly"}'::jsonb,
        '{"mode":"artifact-type-quality-gates"}'::jsonb,
        '{"requiredBeforeProduction":false}'::jsonb,
        '{"provider":"default","model":"default"}'::jsonb,
        '{"seed":"V284__Create_artifact_type_versions"}'::jsonb,
        '{"initial":true}'::jsonb,
        'system',
        CURRENT_TIMESTAMP
    ),
    (
        'business-rules',
        '1.0.0',
        'PRODUCTION',
        'STABLE',
        '{"source":"knowledge/artifact-types.json","schemaRef":"business-rules"}'::jsonb,
        '{"mode":"artifact-type-assembly"}'::jsonb,
        '{"mode":"artifact-type-quality-gates"}'::jsonb,
        '{"requiredBeforeProduction":false}'::jsonb,
        '{"provider":"default","model":"default"}'::jsonb,
        '{"seed":"V284__Create_artifact_type_versions"}'::jsonb,
        '{"initial":true}'::jsonb,
        'system',
        CURRENT_TIMESTAMP
    ),
    (
        'processes',
        '1.0.0',
        'PRODUCTION',
        'STABLE',
        '{"source":"knowledge/artifact-types.json","schemaRef":"processes"}'::jsonb,
        '{"mode":"artifact-type-assembly"}'::jsonb,
        '{"mode":"artifact-type-quality-gates"}'::jsonb,
        '{"requiredBeforeProduction":false}'::jsonb,
        '{"provider":"default","model":"default"}'::jsonb,
        '{"seed":"V284__Create_artifact_type_versions"}'::jsonb,
        '{"initial":true}'::jsonb,
        'system',
        CURRENT_TIMESTAMP
    ),
    (
        'api-integrations',
        '1.0.0',
        'PRODUCTION',
        'STABLE',
        '{"source":"knowledge/artifact-types.json","schemaRef":"api-integrations"}'::jsonb,
        '{"mode":"artifact-type-assembly"}'::jsonb,
        '{"mode":"artifact-type-quality-gates"}'::jsonb,
        '{"requiredBeforeProduction":false}'::jsonb,
        '{"provider":"default","model":"default"}'::jsonb,
        '{"seed":"V284__Create_artifact_type_versions"}'::jsonb,
        '{"initial":true}'::jsonb,
        'system',
        CURRENT_TIMESTAMP
    ),
    (
        'data-model',
        '1.0.0',
        'PRODUCTION',
        'STABLE',
        '{"source":"knowledge/artifact-types.json","schemaRef":"data-model"}'::jsonb,
        '{"mode":"artifact-type-assembly"}'::jsonb,
        '{"mode":"artifact-type-quality-gates"}'::jsonb,
        '{"requiredBeforeProduction":false}'::jsonb,
        '{"provider":"default","model":"default"}'::jsonb,
        '{"seed":"V284__Create_artifact_type_versions"}'::jsonb,
        '{"initial":true}'::jsonb,
        'system',
        CURRENT_TIMESTAMP
    )
ON CONFLICT (artifact_type_key, version) DO NOTHING;

COMMENT ON TABLE artifact_type_versions IS 'Versioned public artifact type contract. Production versions are immutable and each artifact type has at most one production version.';
