CREATE INDEX IF NOT EXISTS idx_agentops_run_signal_values_code_observed
    ON agentops_run_signal_values(signal_code, observed_at DESC);

CREATE INDEX IF NOT EXISTS idx_agentops_run_signal_values_observed
    ON agentops_run_signal_values(observed_at DESC);

CREATE INDEX IF NOT EXISTS idx_agentops_run_signal_values_run_observed
    ON agentops_run_signal_values(run_id, observed_at DESC);

CREATE TABLE IF NOT EXISTS agentops_signal_anomaly_events (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    signal_code VARCHAR(160) NOT NULL,
    metric_code VARCHAR(160),
    project_id UUID,
    model_version_id UUID,
    agent_name VARCHAR(255),
    environment VARCHAR(120),
    observed_value NUMERIC(18, 6),
    expected_min NUMERIC(18, 6),
    expected_max NUMERIC(18, 6),
    baseline_value NUMERIC(18, 6),
    z_score NUMERIC(18, 6),
    drift_score NUMERIC(18, 6),
    severity VARCHAR(40) NOT NULL,
    status VARCHAR(40) NOT NULL,
    first_detected_at TIMESTAMPTZ NOT NULL,
    last_detected_at TIMESTAMPTZ NOT NULL,
    resolved_at TIMESTAMPTZ,
    affected_metric_codes JSONB NOT NULL DEFAULT '[]'::jsonb,
    affected_agent_names JSONB NOT NULL DEFAULT '[]'::jsonb,
    related_run_ids JSONB NOT NULL DEFAULT '[]'::jsonb,
    detection_model VARCHAR(120) NOT NULL DEFAULT 'rolling_zscore_ewma',
    confidence_delta_pct NUMERIC(8, 3),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_agentops_signal_anomaly_events_severity
        CHECK (severity IN ('critical', 'high', 'medium', 'low')),
    CONSTRAINT chk_agentops_signal_anomaly_events_status
        CHECK (status IN ('active', 'resolved', 'watching', 'suppressed'))
);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_anomaly_events_signal_status
    ON agentops_signal_anomaly_events(signal_code, status, first_detected_at DESC);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_anomaly_events_metric
    ON agentops_signal_anomaly_events(metric_code, first_detected_at DESC);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_anomaly_events_project_period
    ON agentops_signal_anomaly_events(project_id, model_version_id, first_detected_at DESC);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_anomaly_events_affected_metrics_gin
    ON agentops_signal_anomaly_events USING GIN(affected_metric_codes);
