CREATE TABLE IF NOT EXISTS agentops_evidence_artifacts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id UUID NOT NULL,
    artifact_type VARCHAR(80) NOT NULL,
    name VARCHAR(255) NOT NULL,
    uri TEXT,
    content_hash VARCHAR(128),
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agentops_evidence_artifacts_run
    ON agentops_evidence_artifacts(run_id, created_at ASC);

CREATE INDEX IF NOT EXISTS idx_agentops_evidence_artifacts_type
    ON agentops_evidence_artifacts(artifact_type);

CREATE TABLE IF NOT EXISTS agentops_run_lineage_events (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id UUID NOT NULL,
    scorecard_id UUID REFERENCES agentops_scorecards(id) ON DELETE CASCADE,
    event_time TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    event_type VARCHAR(120) NOT NULL,
    event_status VARCHAR(40) NOT NULL DEFAULT 'info',
    raw_signal_code VARCHAR(160),
    raw_value JSONB NOT NULL DEFAULT '{}'::jsonb,
    transformation_rule TEXT,
    derived_signal_code VARCHAR(160),
    derived_value NUMERIC(18, 6),
    metric_code VARCHAR(160),
    metric_impact NUMERIC(12, 6),
    weight_impact NUMERIC(12, 6),
    verdict_impact NUMERIC(12, 6),
    evidence_artifact_id UUID REFERENCES agentops_evidence_artifacts(id) ON DELETE SET NULL,
    payload JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agentops_run_lineage_events_run
    ON agentops_run_lineage_events(run_id, event_time ASC);

CREATE INDEX IF NOT EXISTS idx_agentops_run_lineage_events_scorecard
    ON agentops_run_lineage_events(scorecard_id, event_time ASC);

CREATE INDEX IF NOT EXISTS idx_agentops_run_lineage_events_metric
    ON agentops_run_lineage_events(metric_code);

CREATE INDEX IF NOT EXISTS idx_agentops_run_lineage_events_signal
    ON agentops_run_lineage_events(raw_signal_code, derived_signal_code);
