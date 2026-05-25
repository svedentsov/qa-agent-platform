CREATE TABLE IF NOT EXISTS agentops_scenario_generation_runs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID,
    agent_id VARCHAR(255) NOT NULL,
    agent_name VARCHAR(255),
    agent_level VARCHAR(32),
    goal TEXT NOT NULL,
    domain_code VARCHAR(120),
    domain_name VARCHAR(255),
    knowledge_source_ids JSONB NOT NULL DEFAULT '[]'::jsonb,
    check_types JSONB NOT NULL DEFAULT '[]'::jsonb,
    generation_level VARCHAR(64) NOT NULL DEFAULT 'balanced',
    scenario_count_requested INTEGER NOT NULL DEFAULT 0,
    scenario_count_generated INTEGER NOT NULL DEFAULT 0,
    creativity NUMERIC(5, 2) NOT NULL DEFAULT 0.60,
    language VARCHAR(32) NOT NULL DEFAULT 'ru',
    preset_id UUID,
    status VARCHAR(32) NOT NULL DEFAULT 'queued',
    progress_percent INTEGER NOT NULL DEFAULT 0,
    error_message TEXT,
    created_by VARCHAR(255),
    started_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agentops_scenario_generation_runs_project_created
    ON agentops_scenario_generation_runs(project_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agentops_scenario_generation_runs_agent
    ON agentops_scenario_generation_runs(agent_id);

CREATE INDEX IF NOT EXISTS idx_agentops_scenario_generation_runs_status
    ON agentops_scenario_generation_runs(status);

CREATE TABLE IF NOT EXISTS agentops_generated_scenarios (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    generation_run_id UUID NOT NULL REFERENCES agentops_scenario_generation_runs(id) ON DELETE CASCADE,
    package_scenario_id UUID REFERENCES agentops_package_scenarios(id) ON DELETE SET NULL,
    project_id UUID,
    agent_id VARCHAR(255) NOT NULL,
    agent_name VARCHAR(255),
    agent_level VARCHAR(32),
    title VARCHAR(500) NOT NULL,
    description TEXT,
    scenario_type VARCHAR(64) NOT NULL,
    priority VARCHAR(32) NOT NULL DEFAULT 'medium',
    lifecycle_status VARCHAR(32) NOT NULL DEFAULT 'generated',
    confidence_score NUMERIC(6, 4) NOT NULL DEFAULT 0,
    duplicate_score NUMERIC(6, 4),
    duplicate_count INTEGER NOT NULL DEFAULT 0,
    coverage_delta_percent NUMERIC(7, 2),
    estimated_cost_usd NUMERIC(12, 4),
    estimated_duration_seconds NUMERIC(12, 2),
    requires_human_approval BOOLEAN NOT NULL DEFAULT FALSE,
    manual_approval_status VARCHAR(32),
    input_payload JSONB NOT NULL DEFAULT '{}'::jsonb,
    expected_outcome JSONB NOT NULL DEFAULT '{}'::jsonb,
    checked_metrics JSONB NOT NULL DEFAULT '[]'::jsonb,
    pass_criteria JSONB NOT NULL DEFAULT '[]'::jsonb,
    negative_variants_count INTEGER NOT NULL DEFAULT 0,
    edge_cases_count INTEGER NOT NULL DEFAULT 0,
    tags JSONB NOT NULL DEFAULT '[]'::jsonb,
    risk_tags JSONB NOT NULL DEFAULT '[]'::jsonb,
    source_refs JSONB NOT NULL DEFAULT '[]'::jsonb,
    sort_score NUMERIC(8, 4) NOT NULL DEFAULT 0,
    created_by VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agentops_generated_scenarios_project_status
    ON agentops_generated_scenarios(project_id, lifecycle_status);

CREATE INDEX IF NOT EXISTS idx_agentops_generated_scenarios_generation_run
    ON agentops_generated_scenarios(generation_run_id);

CREATE INDEX IF NOT EXISTS idx_agentops_generated_scenarios_agent
    ON agentops_generated_scenarios(agent_id);

CREATE INDEX IF NOT EXISTS idx_agentops_generated_scenarios_type
    ON agentops_generated_scenarios(scenario_type);

CREATE INDEX IF NOT EXISTS idx_agentops_generated_scenarios_priority
    ON agentops_generated_scenarios(priority);

CREATE INDEX IF NOT EXISTS idx_agentops_generated_scenarios_sort_score
    ON agentops_generated_scenarios(sort_score DESC);

CREATE INDEX IF NOT EXISTS idx_agentops_generated_scenarios_created_at
    ON agentops_generated_scenarios(created_at DESC);

CREATE TABLE IF NOT EXISTS agentops_scenario_similarity_links (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    scenario_id UUID NOT NULL REFERENCES agentops_generated_scenarios(id) ON DELETE CASCADE,
    similar_scenario_id UUID REFERENCES agentops_generated_scenarios(id) ON DELETE CASCADE,
    similar_package_scenario_id UUID REFERENCES agentops_package_scenarios(id) ON DELETE CASCADE,
    similarity_score NUMERIC(6, 4) NOT NULL DEFAULT 0,
    reason TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agentops_scenario_similarity_links_scenario
    ON agentops_scenario_similarity_links(scenario_id, similarity_score DESC);

CREATE TABLE IF NOT EXISTS agentops_scenario_generation_presets (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID,
    name VARCHAR(255) NOT NULL,
    description TEXT,
    settings JSONB NOT NULL DEFAULT '{}'::jsonb,
    is_default BOOLEAN NOT NULL DEFAULT FALSE,
    created_by VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agentops_scenario_generation_presets_project
    ON agentops_scenario_generation_presets(project_id, is_default DESC, created_at DESC);
