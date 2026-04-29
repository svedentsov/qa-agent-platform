CREATE TABLE IF NOT EXISTS agentops_run_signal_values (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id UUID NOT NULL,
    scorecard_id UUID REFERENCES agentops_scorecards(id) ON DELETE CASCADE,
    signal_code VARCHAR(160) NOT NULL,
    signal_type VARCHAR(40) NOT NULL,
    value JSONB NOT NULL DEFAULT '{}'::jsonb,
    numeric_value NUMERIC(18, 6),
    unit VARCHAR(80),
    source VARCHAR(160),
    quality_status VARCHAR(40) NOT NULL DEFAULT 'unknown',
    used_metric_codes JSONB NOT NULL DEFAULT '[]'::jsonb,
    formula TEXT,
    provenance JSONB NOT NULL DEFAULT '{}'::jsonb,
    observed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agentops_run_signal_values_run
    ON agentops_run_signal_values(run_id, signal_type, signal_code);

CREATE INDEX IF NOT EXISTS idx_agentops_run_signal_values_scorecard
    ON agentops_run_signal_values(scorecard_id);

CREATE INDEX IF NOT EXISTS idx_agentops_run_signal_values_code
    ON agentops_run_signal_values(signal_code);

CREATE TABLE IF NOT EXISTS agentops_run_trace_events (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id UUID NOT NULL,
    parent_event_id UUID REFERENCES agentops_run_trace_events(id) ON DELETE SET NULL,
    event_type VARCHAR(80) NOT NULL,
    name VARCHAR(255) NOT NULL,
    status VARCHAR(40) NOT NULL DEFAULT 'success',
    started_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    offset_ms BIGINT,
    duration_ms BIGINT,
    payload JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agentops_run_trace_events_run
    ON agentops_run_trace_events(run_id, COALESCE(offset_ms, 0), started_at);

CREATE INDEX IF NOT EXISTS idx_agentops_run_trace_events_type
    ON agentops_run_trace_events(event_type);
