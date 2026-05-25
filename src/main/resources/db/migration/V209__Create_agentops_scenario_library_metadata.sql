CREATE TABLE IF NOT EXISTS agentops_scenario_package_metadata (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    package_id UUID NOT NULL REFERENCES agentops_scenario_packages(id) ON DELETE CASCADE,
    check_type VARCHAR(80) NOT NULL DEFAULT 'functional',
    agent_type VARCHAR(120) NOT NULL DEFAULT 'support-agent',
    owner VARCHAR(255) NOT NULL DEFAULT 'AgentOps',
    lifecycle_status VARCHAR(40) NOT NULL DEFAULT 'approved',
    approval_status VARCHAR(40) NOT NULL DEFAULT 'approved',
    version VARCHAR(40) NOT NULL DEFAULT 'v1.0.0',
    baseline_run_id UUID REFERENCES agentops_evaluation_runs(id) ON DELETE SET NULL,
    baseline_scorecard_id UUID REFERENCES agentops_scorecards(id) ON DELETE SET NULL,
    dataset_refs JSONB NOT NULL DEFAULT '[]'::jsonb,
    tags JSONB NOT NULL DEFAULT '[]'::jsonb,
    approval_requested_by VARCHAR(255),
    approval_requested_at TIMESTAMPTZ,
    approved_by VARCHAR(255),
    approved_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_agentops_scenario_package_metadata_package UNIQUE (package_id)
);

CREATE INDEX IF NOT EXISTS idx_agentops_scenario_package_metadata_status
    ON agentops_scenario_package_metadata(lifecycle_status, approval_status);

CREATE INDEX IF NOT EXISTS idx_agentops_scenario_package_metadata_owner
    ON agentops_scenario_package_metadata(owner);

CREATE INDEX IF NOT EXISTS idx_agentops_scenario_package_metadata_check_type
    ON agentops_scenario_package_metadata(check_type);

CREATE TABLE IF NOT EXISTS agentops_scenario_package_approval_events (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    package_id UUID NOT NULL REFERENCES agentops_scenario_packages(id) ON DELETE CASCADE,
    from_approval_status VARCHAR(40),
    to_approval_status VARCHAR(40) NOT NULL,
    lifecycle_status VARCHAR(40),
    actor VARCHAR(255),
    comment TEXT,
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agentops_scenario_package_approval_events_package
    ON agentops_scenario_package_approval_events(package_id, created_at DESC);

INSERT INTO agentops_scenario_package_metadata (
    package_id,
    check_type,
    agent_type,
    owner,
    lifecycle_status,
    approval_status,
    version,
    dataset_refs,
    tags,
    approved_by,
    approved_at
)
SELECT
    packages.id,
    CASE
        WHEN LOWER(packages.domain_code) LIKE '%rag%' THEN 'rag'
        WHEN LOWER(packages.domain_code) LIKE '%security%' THEN 'regulatory'
        ELSE 'functional'
    END,
    'support-agent',
    'AgentOps',
    'approved',
    'approved',
    'v1.0.0',
    jsonb_build_array(jsonb_build_object(
        'code', CONCAT('DS-', UPPER(REPLACE(packages.code, '_', '-'))),
        'name', CONCAT(packages.name, ' датасет'),
        'kind', 'scenario-package',
        'role', 'primary',
        'records', packages.scenario_count_cache
    )),
    jsonb_build_array(packages.domain_code, packages.code),
    'system',
    NOW()
FROM agentops_scenario_packages packages
ON CONFLICT (package_id) DO NOTHING;
