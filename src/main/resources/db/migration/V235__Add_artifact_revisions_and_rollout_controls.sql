CREATE TABLE IF NOT EXISTS artifact_revisions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    artifact_id UUID NOT NULL REFERENCES artifacts(id) ON DELETE CASCADE,
    run_id UUID REFERENCES artifact_runs(id) ON DELETE SET NULL,
    revision_number INTEGER NOT NULL,
    change_type VARCHAR(40) NOT NULL,
    title VARCHAR(255) NOT NULL,
    payload_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    rendered_markdown TEXT,
    diff_summary_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_by VARCHAR(255),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_artifact_revisions_number UNIQUE (artifact_id, revision_number),
    CONSTRAINT chk_artifact_revisions_change_type
        CHECK (change_type IN ('GENERATED', 'MANUAL_EDIT', 'REVALIDATED', 'PUBLISHED', 'DEPRECATED'))
);

CREATE INDEX IF NOT EXISTS idx_artifact_revisions_artifact
    ON artifact_revisions(artifact_id, revision_number DESC);

CREATE TABLE IF NOT EXISTS artifact_agent_feature_flags (
    key VARCHAR(120) PRIMARY KEY,
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    description TEXT,
    metadata_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

INSERT INTO artifact_agent_feature_flags (key, enabled, description, metadata_json)
VALUES
    ('artifact-agent-mvp', TRUE, 'Enables MVP Artifact Agent entry points in the knowledge UI.', '{"phase":"MVP"}'::jsonb),
    ('artifact-agent-template-builder', TRUE, 'Enables template builder controls for artifact agents.', '{"phase":"builder"}'::jsonb),
    ('artifact-agent-evals', FALSE, 'Enables golden dataset regression checks for artifact agents.', '{"phase":"evals"}'::jsonb)
ON CONFLICT (key) DO NOTHING;
