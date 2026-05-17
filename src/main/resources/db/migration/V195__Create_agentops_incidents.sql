CREATE TABLE IF NOT EXISTS agentops_incidents (
    id UUID PRIMARY KEY,
    incident_key VARCHAR(80) NOT NULL UNIQUE,
    alert_id UUID UNIQUE REFERENCES agent_alerts(id) ON DELETE SET NULL,
    project_id UUID,
    model_version_id UUID,
    severity VARCHAR(40) NOT NULL DEFAULT 'critical',
    status VARCHAR(40) NOT NULL DEFAULT 'open',
    title VARCHAR(500) NOT NULL,
    summary TEXT,
    owner_team VARCHAR(160),
    assigned_to VARCHAR(255),
    details JSONB NOT NULL DEFAULT '{}'::jsonb,
    opened_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    acknowledged_at TIMESTAMPTZ,
    resolved_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agentops_incidents_scope_status
    ON agentops_incidents(project_id, model_version_id, status, opened_at DESC);

CREATE INDEX IF NOT EXISTS idx_agentops_incidents_alert
    ON agentops_incidents(alert_id);
