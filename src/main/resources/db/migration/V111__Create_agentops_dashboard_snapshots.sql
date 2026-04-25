-- =====================================================
-- Snapshots для AgentOps Observability dashboard
-- =====================================================

CREATE TABLE IF NOT EXISTS agentops_dashboard_snapshots
(
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    dashboard_type VARCHAR(100) NOT NULL,
    period_start TIMESTAMP WITH TIME ZONE NOT NULL,
    period_end TIMESTAMP WITH TIME ZONE NOT NULL,
    project_id UUID,
    granularity VARCHAR(512) NOT NULL,
    payload_json JSONB NOT NULL,
    generated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    expires_at TIMESTAMP WITH TIME ZONE
);

CREATE INDEX IF NOT EXISTS idx_agentops_snapshot_lookup
    ON agentops_dashboard_snapshots (dashboard_type, period_start, period_end, granularity, generated_at DESC);

CREATE INDEX IF NOT EXISTS idx_agentops_snapshot_project
    ON agentops_dashboard_snapshots (project_id);

CREATE INDEX IF NOT EXISTS idx_agentops_snapshot_expires
    ON agentops_dashboard_snapshots (expires_at);

COMMENT ON TABLE agentops_dashboard_snapshots IS 'Кэш-снимки агрегированного AgentOps dashboard';
COMMENT ON COLUMN agentops_dashboard_snapshots.payload_json IS 'Сериализованный payload ответа dashboard';
