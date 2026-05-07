CREATE TABLE IF NOT EXISTS agentops_what_if_scenarios (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    model_version_id UUID NOT NULL REFERENCES agentops_evaluation_model_versions(id) ON DELETE CASCADE,
    project_id UUID,
    agent_name VARCHAR(255),
    agent_level VARCHAR(20),
    source_run_id UUID,
    name VARCHAR(255) NOT NULL,
    request_payload JSONB NOT NULL DEFAULT '{}'::jsonb,
    response_summary JSONB NOT NULL DEFAULT '{}'::jsonb,
    total_score NUMERIC(8, 4),
    verdict VARCHAR(50),
    created_by VARCHAR(255) NOT NULL DEFAULT 'system',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agentops_what_if_scenarios_model_version
    ON agentops_what_if_scenarios(model_version_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agentops_what_if_scenarios_project_agent
    ON agentops_what_if_scenarios(project_id, agent_name, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agentops_what_if_scenarios_created_by
    ON agentops_what_if_scenarios(created_by, created_at DESC);
