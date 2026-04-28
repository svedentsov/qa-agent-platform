ALTER TABLE agentops_source_health_snapshots
    ADD COLUMN IF NOT EXISTS environment VARCHAR(80) NOT NULL DEFAULT 'prod';

ALTER TABLE agentops_signal_quality_events
    ADD COLUMN IF NOT EXISTS environment VARCHAR(80) NOT NULL DEFAULT 'prod';

CREATE INDEX IF NOT EXISTS idx_agentops_source_health_env_period_risk
    ON agentops_source_health_snapshots(environment, period_end DESC, risk_level);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_quality_events_env_type_severity
    ON agentops_signal_quality_events(environment, event_type, severity, detected_at DESC);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_quality_events_period
    ON agentops_signal_quality_events(detected_at DESC, resolved_at);

CREATE INDEX IF NOT EXISTS idx_agentops_metric_results_agent_metric_period
    ON agentops_metric_results(agent_name, metric_code, calculated_at DESC);

CREATE INDEX IF NOT EXISTS idx_agentops_recommendations_source_status
    ON agentops_recommendations(source_id, status, created_at DESC);
