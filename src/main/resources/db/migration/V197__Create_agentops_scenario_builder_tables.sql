CREATE TABLE IF NOT EXISTS agentops_scenario_drafts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID,
    package_code VARCHAR(120),
    name VARCHAR(255) NOT NULL,
    goal TEXT NOT NULL,
    agent_id VARCHAR(255) NOT NULL,
    agent_level VARCHAR(32),
    prompt_version_id VARCHAR(255),
    model_id VARCHAR(255) NOT NULL,
    dataset_id UUID,
    knowledge_source_id UUID,
    check_type VARCHAR(64) NOT NULL,
    quality_threshold NUMERIC(5, 2) NOT NULL DEFAULT 90.00,
    expected_json_schema_artifact_id UUID,
    expected_json_schema_name VARCHAR(255),
    success_criteria TEXT,
    require_human_approval BOOLEAN NOT NULL DEFAULT FALSE,
    save_artifacts BOOLEAN NOT NULL DEFAULT TRUE,
    compare_with_baseline BOOLEAN NOT NULL DEFAULT FALSE,
    baseline_id UUID,
    test_data_config JSONB NOT NULL DEFAULT '{}'::jsonb,
    edge_cases_config JSONB NOT NULL DEFAULT '{}'::jsonb,
    negative_scenarios_config JSONB NOT NULL DEFAULT '{}'::jsonb,
    load_run_config JSONB NOT NULL DEFAULT '{}'::jsonb,
    trace_check_config JSONB NOT NULL DEFAULT '{}'::jsonb,
    pipeline_config JSONB NOT NULL DEFAULT '{}'::jsonb,
    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',
    created_by VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agentops_scenario_drafts_project_id
    ON agentops_scenario_drafts(project_id);

CREATE INDEX IF NOT EXISTS idx_agentops_scenario_drafts_status
    ON agentops_scenario_drafts(status);

CREATE INDEX IF NOT EXISTS idx_agentops_scenario_drafts_created_at
    ON agentops_scenario_drafts(created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agentops_scenario_drafts_agent_id
    ON agentops_scenario_drafts(agent_id);

CREATE TABLE IF NOT EXISTS agentops_evaluation_run_steps (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id UUID NOT NULL REFERENCES agentops_evaluation_runs(id) ON DELETE CASCADE,
    step_key VARCHAR(64) NOT NULL,
    step_order INTEGER NOT NULL,
    title VARCHAR(255) NOT NULL,
    description TEXT,
    status VARCHAR(32) NOT NULL,
    badge VARCHAR(255),
    color_token VARCHAR(64),
    started_at TIMESTAMPTZ,
    finished_at TIMESTAMPTZ,
    duration_ms BIGINT,
    metrics JSONB NOT NULL DEFAULT '{}'::jsonb,
    error_message TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_agentops_evaluation_run_steps_run_key UNIQUE (run_id, step_key)
);

CREATE INDEX IF NOT EXISTS idx_agentops_evaluation_run_steps_run_id
    ON agentops_evaluation_run_steps(run_id, step_order);

CREATE INDEX IF NOT EXISTS idx_agentops_evaluation_run_steps_status
    ON agentops_evaluation_run_steps(status);
