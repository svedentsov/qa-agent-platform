ALTER TABLE agentops_dashboard_presets
    ADD COLUMN IF NOT EXISTS dashboard_type VARCHAR(64) NOT NULL DEFAULT 'observability';

CREATE INDEX IF NOT EXISTS idx_agentops_dashboard_presets_user_type_updated
    ON agentops_dashboard_presets(user_id, dashboard_type, updated_at DESC);

DROP INDEX IF EXISTS ux_agentops_dashboard_presets_user_name;

CREATE UNIQUE INDEX IF NOT EXISTS ux_agentops_dashboard_presets_user_type_name
    ON agentops_dashboard_presets(user_id, dashboard_type, name);
