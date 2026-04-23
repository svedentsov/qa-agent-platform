CREATE TABLE IF NOT EXISTS agentops_dashboard_presets (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id VARCHAR(255) NOT NULL,
    name VARCHAR(255) NOT NULL,
    filter_config JSONB NOT NULL DEFAULT '{}'::jsonb,
    layout_config JSONB NOT NULL DEFAULT '{}'::jsonb,
    is_default BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agentops_dashboard_presets_user_id
    ON agentops_dashboard_presets(user_id);

CREATE INDEX IF NOT EXISTS idx_agentops_dashboard_presets_user_updated
    ON agentops_dashboard_presets(user_id, updated_at DESC);

CREATE UNIQUE INDEX IF NOT EXISTS ux_agentops_dashboard_presets_user_name
    ON agentops_dashboard_presets(user_id, name);

CREATE OR REPLACE FUNCTION set_agentops_dashboard_presets_updated_at()
RETURNS TRIGGER AS $$
BEGIN
    NEW.updated_at = NOW();
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_agentops_dashboard_presets_updated_at ON agentops_dashboard_presets;
CREATE TRIGGER trg_agentops_dashboard_presets_updated_at
    BEFORE UPDATE ON agentops_dashboard_presets
    FOR EACH ROW
EXECUTE FUNCTION set_agentops_dashboard_presets_updated_at();
