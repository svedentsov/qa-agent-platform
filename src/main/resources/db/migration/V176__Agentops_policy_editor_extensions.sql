ALTER TABLE agentops_evaluation_models
    ADD COLUMN IF NOT EXISTS applicability_scope VARCHAR(64) NOT NULL DEFAULT 'all_projects',
    ADD COLUMN IF NOT EXISTS response_language VARCHAR(32) NOT NULL DEFAULT 'any',
    ADD COLUMN IF NOT EXISTS profile_kind VARCHAR(32) NOT NULL DEFAULT 'profile',
    ADD COLUMN IF NOT EXISTS is_starred BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS archived_at TIMESTAMPTZ;

ALTER TABLE agentops_evaluation_model_versions
    ADD COLUMN IF NOT EXISTS source_version_id UUID REFERENCES agentops_evaluation_model_versions(id);

ALTER TABLE agentops_evaluation_model_metric_rules
    ADD COLUMN IF NOT EXISTS hard_gate_action VARCHAR(32) NOT NULL DEFAULT 'block',
    ADD COLUMN IF NOT EXISTS severity VARCHAR(32) NOT NULL DEFAULT 'medium';

ALTER TABLE agentops_evaluation_model_group_rules
    ADD COLUMN IF NOT EXISTS hard_gate_action VARCHAR(32) NOT NULL DEFAULT 'block',
    ADD COLUMN IF NOT EXISTS severity VARCHAR(32) NOT NULL DEFAULT 'medium';

UPDATE agentops_evaluation_model_metric_rules
SET severity = 'critical',
    hard_gate_action = CASE
        WHEN LOWER(COALESCE(hard_gate_mode, 'blocking')) = 'conditional' THEN 'review'
        WHEN LOWER(COALESCE(hard_gate_mode, 'blocking')) = 'warning' THEN 'escalate'
        ELSE 'block'
    END
WHERE is_hard_gate = TRUE
  AND severity = 'medium';

UPDATE agentops_evaluation_model_group_rules
SET severity = 'critical',
    hard_gate_action = CASE
        WHEN LOWER(COALESCE(hard_gate_mode, 'blocking')) = 'conditional' THEN 'review'
        WHEN LOWER(COALESCE(hard_gate_mode, 'blocking')) = 'warning' THEN 'escalate'
        ELSE 'block'
    END
WHERE is_hard_gate = TRUE
  AND severity = 'medium';

CREATE INDEX IF NOT EXISTS idx_agentops_evaluation_models_profile_status
    ON agentops_evaluation_models(profile_kind, status, updated_at DESC);

CREATE INDEX IF NOT EXISTS idx_agentops_evaluation_models_applicability
    ON agentops_evaluation_models(project_id, applicability_scope);

CREATE INDEX IF NOT EXISTS idx_agentops_evaluation_model_versions_source
    ON agentops_evaluation_model_versions(source_version_id);
