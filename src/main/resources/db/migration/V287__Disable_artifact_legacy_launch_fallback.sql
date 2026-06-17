INSERT INTO artifact_agent_feature_flags (key, enabled, description, metadata_json)
VALUES (
    'artifact-agents.disable-legacy-fallback',
    TRUE,
    'Disables legacy template/skill/validator fallback for new artifact agent launches.',
    '{"phase":"legacy-deactivation","status":"disabled-for-new-runs"}'::jsonb
)
ON CONFLICT (key) DO UPDATE
SET enabled = TRUE,
    description = EXCLUDED.description,
    metadata_json = artifact_agent_feature_flags.metadata_json || EXCLUDED.metadata_json;
