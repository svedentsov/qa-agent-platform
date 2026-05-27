CREATE TABLE IF NOT EXISTS agentops_scenario_package_reviewers (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    package_id UUID NOT NULL REFERENCES agentops_scenario_packages(id) ON DELETE CASCADE,
    role_code VARCHAR(80) NOT NULL,
    role_label VARCHAR(160) NOT NULL,
    reviewer_id VARCHAR(255),
    reviewer_name VARCHAR(255),
    status VARCHAR(40) NOT NULL DEFAULT 'pending',
    required BOOLEAN NOT NULL DEFAULT TRUE,
    comment TEXT,
    sla_due_at TIMESTAMPTZ,
    acted_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_agentops_scenario_package_reviewers_package_role UNIQUE (package_id, role_code)
);

CREATE INDEX IF NOT EXISTS idx_agentops_scenario_package_reviewers_package
    ON agentops_scenario_package_reviewers(package_id, required DESC, role_code);

CREATE TABLE IF NOT EXISTS agentops_scenario_package_comments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    package_id UUID NOT NULL REFERENCES agentops_scenario_packages(id) ON DELETE CASCADE,
    author_id VARCHAR(255),
    author_name VARCHAR(255),
    author_role VARCHAR(120),
    comment_type VARCHAR(40) NOT NULL DEFAULT 'info',
    body TEXT NOT NULL,
    resolved BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agentops_scenario_package_comments_package
    ON agentops_scenario_package_comments(package_id, created_at DESC);

CREATE TABLE IF NOT EXISTS agentops_scenario_package_publication_schedules (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    package_id UUID NOT NULL REFERENCES agentops_scenario_packages(id) ON DELETE CASCADE,
    target_environment VARCHAR(80) NOT NULL,
    strategy VARCHAR(80) NOT NULL,
    window_start TIMESTAMPTZ,
    window_end TIMESTAMPTZ,
    notifications_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    status VARCHAR(40) NOT NULL DEFAULT 'scheduled',
    created_by VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agentops_scenario_package_publication_schedules_package
    ON agentops_scenario_package_publication_schedules(package_id, created_at DESC);

CREATE TABLE IF NOT EXISTS agentops_scenario_package_rollback_tests (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    package_id UUID NOT NULL REFERENCES agentops_scenario_packages(id) ON DELETE CASCADE,
    run_id UUID REFERENCES agentops_evaluation_runs(id) ON DELETE SET NULL,
    status VARCHAR(40) NOT NULL DEFAULT 'not_run',
    target_version VARCHAR(80),
    details JSONB NOT NULL DEFAULT '{}'::jsonb,
    started_at TIMESTAMPTZ,
    finished_at TIMESTAMPTZ,
    created_by VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agentops_scenario_package_rollback_tests_package
    ON agentops_scenario_package_rollback_tests(package_id, created_at DESC);
