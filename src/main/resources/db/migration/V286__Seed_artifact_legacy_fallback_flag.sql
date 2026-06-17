INSERT INTO artifact_agent_feature_flags (key, enabled, description, metadata_json)
VALUES (
    'artifact-agents.disable-legacy-fallback',
    FALSE,
    'Disables legacy template/skill/validator fallback for artifact type runtime in test and canary environments.',
    '{"phase":"legacy-migration","owner":"artifact-type"}'::jsonb
)
ON CONFLICT (key) DO NOTHING;
