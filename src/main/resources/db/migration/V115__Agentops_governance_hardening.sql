CREATE TABLE IF NOT EXISTS agentops_metric_results (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    scorecard_id UUID REFERENCES agentops_scorecards(id) ON DELETE CASCADE,
    model_version_id UUID NOT NULL REFERENCES agentops_evaluation_model_versions(id) ON DELETE CASCADE,
    project_id UUID,
    agent_name VARCHAR(255),
    metric_code VARCHAR(120) NOT NULL,
    metric_name VARCHAR(255),
    group_code VARCHAR(120),
    group_name VARCHAR(255),
    raw_value NUMERIC(18, 6),
    normalized_score NUMERIC(8, 3),
    weight_percent NUMERIC(8, 3),
    contribution NUMERIC(10, 3),
    status VARCHAR(40) NOT NULL,
    hard_gate BOOLEAN NOT NULL DEFAULT FALSE,
    period_start TIMESTAMPTZ,
    period_end TIMESTAMPTZ,
    calculated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agentops_metric_results_scorecard
    ON agentops_metric_results(scorecard_id);

CREATE INDEX IF NOT EXISTS idx_agentops_metric_results_lookup
    ON agentops_metric_results(model_version_id, project_id, agent_name, metric_code, calculated_at DESC);

CREATE TABLE IF NOT EXISTS agentops_model_validation_runs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    model_version_id UUID NOT NULL REFERENCES agentops_evaluation_model_versions(id) ON DELETE CASCADE,
    run_type VARCHAR(40) NOT NULL,
    status VARCHAR(40) NOT NULL,
    total_weight_percent NUMERIC(8, 3),
    total_score NUMERIC(10, 3),
    verdict VARCHAR(40),
    issues JSONB NOT NULL DEFAULT '[]'::jsonb,
    details JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_by VARCHAR(255) NOT NULL DEFAULT 'system',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agentops_model_validation_runs_version
    ON agentops_model_validation_runs(model_version_id, created_at DESC);

CREATE TABLE IF NOT EXISTS agentops_audit_events (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID,
    entity_type VARCHAR(80) NOT NULL,
    entity_id UUID,
    action VARCHAR(80) NOT NULL,
    actor VARCHAR(255) NOT NULL DEFAULT 'system',
    details JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agentops_audit_events_entity
    ON agentops_audit_events(entity_type, entity_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agentops_audit_events_project
    ON agentops_audit_events(project_id, created_at DESC);

ALTER TABLE agentops_recommendations
    ADD COLUMN IF NOT EXISTS assigned_to VARCHAR(255),
    ADD COLUMN IF NOT EXISTS closed_at TIMESTAMPTZ;

CREATE INDEX IF NOT EXISTS idx_agentops_recommendations_lifecycle
    ON agentops_recommendations(status, updated_at DESC);
