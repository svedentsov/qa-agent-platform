CREATE TABLE IF NOT EXISTS agentops_ab_experiments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID,
    code VARCHAR(120) NOT NULL UNIQUE,
    name VARCHAR(255) NOT NULL,
    description TEXT,
    experiment_type VARCHAR(64) NOT NULL DEFAULT 'PROMPT',
    scenario_name VARCHAR(255),
    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',
    environment VARCHAR(64),
    period_start TIMESTAMPTZ,
    period_end TIMESTAMPTZ,
    owner_name VARCHAR(255),
    current_run_id UUID,
    winning_variant_id UUID,
    confidence NUMERIC(5, 2),
    summary JSONB NOT NULL DEFAULT '{}'::jsonb,
    problem_cases JSONB NOT NULL DEFAULT '[]'::jsonb,
    recommendations JSONB NOT NULL DEFAULT '[]'::jsonb,
    created_by VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agentops_ab_experiments_project_id
    ON agentops_ab_experiments(project_id);

CREATE INDEX IF NOT EXISTS idx_agentops_ab_experiments_status
    ON agentops_ab_experiments(status);

CREATE INDEX IF NOT EXISTS idx_agentops_ab_experiments_updated_at
    ON agentops_ab_experiments(updated_at DESC);

CREATE TABLE IF NOT EXISTS agentops_ab_experiment_variants (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    experiment_id UUID NOT NULL REFERENCES agentops_ab_experiments(id) ON DELETE CASCADE,
    role VARCHAR(32) NOT NULL,
    label VARCHAR(120) NOT NULL,
    version_label VARCHAR(64),
    model_version_id UUID,
    prompt_id UUID,
    prompt_version VARCHAR(64),
    prompt_title VARCHAR(255),
    prompt_content TEXT NOT NULL,
    prompt_variables JSONB NOT NULL DEFAULT '{}'::jsonb,
    author_name VARCHAR(255),
    token_count INTEGER NOT NULL DEFAULT 0,
    is_primary BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_agentops_ab_variant_role UNIQUE (experiment_id, role)
);

CREATE INDEX IF NOT EXISTS idx_agentops_ab_variants_experiment_id
    ON agentops_ab_experiment_variants(experiment_id);

CREATE TABLE IF NOT EXISTS agentops_ab_experiment_runs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    experiment_id UUID NOT NULL REFERENCES agentops_ab_experiments(id) ON DELETE CASCADE,
    baseline_evaluation_run_id UUID,
    variant_evaluation_run_id UUID,
    status VARCHAR(32) NOT NULL DEFAULT 'RUNNING',
    progress_percent NUMERIC(5, 2) NOT NULL DEFAULT 0,
    started_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    created_by VARCHAR(255),
    summary JSONB NOT NULL DEFAULT '{}'::jsonb,
    error_message TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agentops_ab_runs_experiment_id
    ON agentops_ab_experiment_runs(experiment_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agentops_ab_runs_status
    ON agentops_ab_experiment_runs(status);

CREATE TABLE IF NOT EXISTS agentops_ab_experiment_metric_snapshots (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    experiment_id UUID NOT NULL REFERENCES agentops_ab_experiments(id) ON DELETE CASCADE,
    run_id UUID REFERENCES agentops_ab_experiment_runs(id) ON DELETE SET NULL,
    metric_code VARCHAR(120) NOT NULL,
    metric_name VARCHAR(255) NOT NULL,
    unit VARCHAR(32),
    direction VARCHAR(32) NOT NULL DEFAULT 'HIGHER_IS_BETTER',
    baseline_value NUMERIC(18, 6),
    variant_value NUMERIC(18, 6),
    delta_value NUMERIC(18, 6),
    delta_percent NUMERIC(10, 4),
    baseline_series JSONB NOT NULL DEFAULT '[]'::jsonb,
    variant_series JSONB NOT NULL DEFAULT '[]'::jsonb,
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_agentops_ab_metric_snapshot UNIQUE (experiment_id, metric_code)
);

CREATE INDEX IF NOT EXISTS idx_agentops_ab_metric_snapshots_experiment_id
    ON agentops_ab_experiment_metric_snapshots(experiment_id, sort_order);

CREATE TABLE IF NOT EXISTS agentops_ab_experiment_run_steps (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    ab_run_id UUID NOT NULL REFERENCES agentops_ab_experiment_runs(id) ON DELETE CASCADE,
    step_key VARCHAR(64) NOT NULL,
    step_order INTEGER NOT NULL,
    title VARCHAR(255) NOT NULL,
    description TEXT,
    status VARCHAR(32) NOT NULL DEFAULT 'PENDING',
    progress_percent NUMERIC(5, 2) NOT NULL DEFAULT 0,
    started_at TIMESTAMPTZ,
    finished_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_agentops_ab_run_step_key UNIQUE (ab_run_id, step_key)
);

CREATE INDEX IF NOT EXISTS idx_agentops_ab_run_steps_run_id
    ON agentops_ab_experiment_run_steps(ab_run_id, step_order);
