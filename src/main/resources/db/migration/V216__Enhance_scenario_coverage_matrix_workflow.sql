CREATE TABLE IF NOT EXISTS agentops_scenario_coverage_matrix_saved_views (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    owner VARCHAR(255) NOT NULL,
    name VARCHAR(160) NOT NULL,
    description TEXT,
    filters JSONB NOT NULL DEFAULT '{}'::jsonb,
    visible_dimensions JSONB NOT NULL DEFAULT '[]'::jsonb,
    density VARCHAR(32) NOT NULL DEFAULT 'comfortable',
    color_mode VARCHAR(32) NOT NULL DEFAULT 'default',
    shared BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_agentops_scenario_coverage_matrix_saved_views_owner_name UNIQUE (owner, name)
);

CREATE INDEX IF NOT EXISTS idx_agentops_scenario_coverage_matrix_saved_views_owner
    ON agentops_scenario_coverage_matrix_saved_views(owner, updated_at DESC);

CREATE TABLE IF NOT EXISTS agentops_scenario_coverage_daily_snapshots (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID,
    model_version_id UUID,
    snapshot_date DATE NOT NULL,
    agent_name VARCHAR(255) NOT NULL,
    agent_level VARCHAR(32),
    dimension_key VARCHAR(80) NOT NULL,
    environment VARCHAR(80),
    version VARCHAR(80),
    scenario_count INTEGER NOT NULL DEFAULT 0,
    coverage NUMERIC(8,2),
    runs_count INTEGER NOT NULL DEFAULT 0,
    failed_count INTEGER NOT NULL DEFAULT 0,
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE UNIQUE INDEX IF NOT EXISTS ux_agentops_scenario_coverage_daily_snapshots_scope
    ON agentops_scenario_coverage_daily_snapshots(
        snapshot_date,
        COALESCE(project_id, '00000000-0000-0000-0000-000000000000'::uuid),
        COALESCE(model_version_id, '00000000-0000-0000-0000-000000000000'::uuid),
        agent_name,
        dimension_key,
        COALESCE(environment, ''),
        COALESCE(version, '')
    );

CREATE INDEX IF NOT EXISTS idx_agentops_scenario_coverage_daily_snapshots_date
    ON agentops_scenario_coverage_daily_snapshots(snapshot_date DESC);

CREATE INDEX IF NOT EXISTS idx_agentops_scenario_coverage_daily_snapshots_agent_dimension
    ON agentops_scenario_coverage_daily_snapshots(agent_name, dimension_key, snapshot_date DESC);
