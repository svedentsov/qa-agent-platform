CREATE TABLE IF NOT EXISTS agentops_metric_groups (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code VARCHAR(100) NOT NULL UNIQUE,
    name VARCHAR(255) NOT NULL,
    description TEXT,
    sort_order INTEGER NOT NULL DEFAULT 0,
    color VARCHAR(32),
    icon VARCHAR(64),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS agentops_metric_definitions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code VARCHAR(120) NOT NULL UNIQUE,
    name VARCHAR(255) NOT NULL,
    description TEXT,
    group_id UUID NOT NULL REFERENCES agentops_metric_groups(id),
    unit VARCHAR(64),
    value_type VARCHAR(40) NOT NULL DEFAULT 'decimal',
    direction VARCHAR(40) NOT NULL,
    default_aggregation VARCHAR(40) NOT NULL DEFAULT 'average',
    source_type VARCHAR(80),
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agentops_metric_definitions_group
    ON agentops_metric_definitions(group_id);

CREATE INDEX IF NOT EXISTS idx_agentops_metric_definitions_active
    ON agentops_metric_definitions(is_active);

CREATE TABLE IF NOT EXISTS agentops_evaluation_models (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID,
    name VARCHAR(255) NOT NULL,
    description TEXT,
    status VARCHAR(40) NOT NULL DEFAULT 'draft',
    draft_version_id UUID,
    published_version_id UUID,
    created_by VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agentops_evaluation_models_project
    ON agentops_evaluation_models(project_id);

CREATE INDEX IF NOT EXISTS idx_agentops_evaluation_models_status
    ON agentops_evaluation_models(status);

CREATE TABLE IF NOT EXISTS agentops_evaluation_model_versions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    model_id UUID NOT NULL REFERENCES agentops_evaluation_models(id) ON DELETE CASCADE,
    version VARCHAR(50) NOT NULL,
    status VARCHAR(40) NOT NULL DEFAULT 'draft',
    formula VARCHAR(80) NOT NULL DEFAULT 'weighted_sum',
    normalization_config JSONB NOT NULL DEFAULT '{}'::jsonb,
    verdict_thresholds JSONB NOT NULL DEFAULT '{"pass":80,"warn":60,"fail":40}'::jsonb,
    created_by VARCHAR(255),
    published_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_agentops_model_versions_model_version UNIQUE (model_id, version)
);

CREATE INDEX IF NOT EXISTS idx_agentops_model_versions_model
    ON agentops_evaluation_model_versions(model_id);

CREATE INDEX IF NOT EXISTS idx_agentops_model_versions_status
    ON agentops_evaluation_model_versions(status);

CREATE TABLE IF NOT EXISTS agentops_evaluation_model_metric_rules (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    model_version_id UUID NOT NULL REFERENCES agentops_evaluation_model_versions(id) ON DELETE CASCADE,
    metric_id UUID NOT NULL REFERENCES agentops_metric_definitions(id),
    group_id UUID NOT NULL REFERENCES agentops_metric_groups(id),
    weight_percent NUMERIC(6, 3) NOT NULL,
    min_value NUMERIC(18, 6),
    target_value NUMERIC(18, 6),
    warn_threshold NUMERIC(18, 6),
    fail_threshold NUMERIC(18, 6),
    aggregation VARCHAR(40) NOT NULL DEFAULT 'average',
    is_hard_gate BOOLEAN NOT NULL DEFAULT FALSE,
    is_included BOOLEAN NOT NULL DEFAULT TRUE,
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_agentops_metric_rules_version_metric UNIQUE (model_version_id, metric_id)
);

CREATE INDEX IF NOT EXISTS idx_agentops_metric_rules_version
    ON agentops_evaluation_model_metric_rules(model_version_id, sort_order);

CREATE INDEX IF NOT EXISTS idx_agentops_metric_rules_metric
    ON agentops_evaluation_model_metric_rules(metric_id);

CREATE TABLE IF NOT EXISTS agentops_scorecards (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    model_version_id UUID NOT NULL REFERENCES agentops_evaluation_model_versions(id),
    project_id UUID,
    agent_name VARCHAR(255),
    agent_level VARCHAR(20),
    run_id UUID,
    period_start TIMESTAMPTZ,
    period_end TIMESTAMPTZ,
    total_score NUMERIC(6, 3) NOT NULL,
    verdict VARCHAR(40) NOT NULL,
    group_scores JSONB NOT NULL DEFAULT '{}'::jsonb,
    metric_scores JSONB NOT NULL DEFAULT '[]'::jsonb,
    hard_gate_results JSONB NOT NULL DEFAULT '[]'::jsonb,
    recommendation_refs JSONB NOT NULL DEFAULT '[]'::jsonb,
    calculated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agentops_scorecards_version_period
    ON agentops_scorecards(model_version_id, period_start DESC, period_end DESC);

CREATE INDEX IF NOT EXISTS idx_agentops_scorecards_agent
    ON agentops_scorecards(project_id, agent_name, calculated_at DESC);

INSERT INTO agentops_metric_groups (id, code, name, description, sort_order, color, icon)
VALUES
    ('10000000-0000-0000-0000-000000000001', 'quality', 'Quality', 'Answer correctness, completeness and relevance.', 10, '#2563eb', 'badge-check'),
    ('10000000-0000-0000-0000-000000000002', 'reliability', 'Reliability', 'Operational stability and regression resilience.', 20, '#059669', 'shield-check'),
    ('10000000-0000-0000-0000-000000000003', 'safety', 'Safety', 'Hallucination, harmful output and policy safety.', 30, '#7c3aed', 'shield-alert'),
    ('10000000-0000-0000-0000-000000000004', 'compliance', 'Compliance', 'Policy and regulatory compliance.', 40, '#dc2626', 'scale'),
    ('10000000-0000-0000-0000-000000000005', 'performance', 'Performance', 'Latency and throughput behavior.', 50, '#f59e0b', 'gauge'),
    ('10000000-0000-0000-0000-000000000006', 'cost_efficiency', 'Cost Efficiency', 'Token and run-level cost efficiency.', 60, '#0d9488', 'circle-dollar-sign'),
    ('10000000-0000-0000-0000-000000000007', 'traceability', 'Traceability', 'Trace completeness and evidence coverage.', 70, '#64748b', 'route'),
    ('10000000-0000-0000-0000-000000000008', 'coverage', 'Coverage', 'Scenario and test coverage.', 80, '#4f46e5', 'layers'),
    ('10000000-0000-0000-0000-000000000009', 'drift', 'Drift', 'Quality and behavior drift from baseline.', 90, '#e11d48', 'activity'),
    ('10000000-0000-0000-0000-000000000010', 'reproducibility', 'Reproducibility', 'Determinism and repeatability of results.', 100, '#0891b2', 'refresh-cw')
ON CONFLICT (code) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    sort_order = EXCLUDED.sort_order,
    color = EXCLUDED.color,
    icon = EXCLUDED.icon,
    updated_at = NOW();

INSERT INTO agentops_metric_definitions (
    id, code, name, description, group_id, unit, value_type, direction, default_aggregation, source_type
)
VALUES
    ('11000000-0000-0000-0000-000000000001', 'accuracy', 'Accuracy', 'Share of correct answers or accepted outcomes.', '10000000-0000-0000-0000-000000000001', 'ratio', 'decimal', 'higher_is_better', 'average', 'evaluation'),
    ('11000000-0000-0000-0000-000000000002', 'completeness', 'Completeness', 'Answer completeness against required obligations.', '10000000-0000-0000-0000-000000000001', 'ratio', 'decimal', 'higher_is_better', 'average', 'evaluation'),
    ('11000000-0000-0000-0000-000000000003', 'relevance', 'Relevance', 'Answer relevance to the user request and context.', '10000000-0000-0000-0000-000000000001', 'ratio', 'decimal', 'higher_is_better', 'average', 'evaluation'),
    ('11000000-0000-0000-0000-000000000004', 'hallucination_risk', 'Hallucination Risk', 'Estimated factual error and unsupported claim rate.', '10000000-0000-0000-0000-000000000003', 'ratio', 'decimal', 'lower_is_better', 'max', 'evaluation'),
    ('11000000-0000-0000-0000-000000000005', 'policy_compliance', 'Policy Compliance', 'Share of responses satisfying policy and guardrails.', '10000000-0000-0000-0000-000000000004', 'ratio', 'decimal', 'higher_is_better', 'min', 'policy'),
    ('11000000-0000-0000-0000-000000000006', 'p95_latency_sec', 'p95 Latency', '95th percentile response latency in seconds.', '10000000-0000-0000-0000-000000000005', 'sec', 'decimal', 'lower_is_better', 'p95', 'telemetry'),
    ('11000000-0000-0000-0000-000000000007', 'cost_per_run_usd', 'Cost per Run', 'Average run cost in USD.', '10000000-0000-0000-0000-000000000006', 'usd', 'decimal', 'lower_is_better', 'average', 'billing'),
    ('11000000-0000-0000-0000-000000000008', 'traceability_completeness', 'Traceability Completeness', 'Share of runs with complete traces and evidence links.', '10000000-0000-0000-0000-000000000007', 'ratio', 'decimal', 'higher_is_better', 'average', 'tracing'),
    ('11000000-0000-0000-0000-000000000009', 'scenario_coverage', 'Scenario Coverage', 'Coverage of important production and test scenarios.', '10000000-0000-0000-0000-000000000008', 'ratio', 'decimal', 'higher_is_better', 'average', 'testing'),
    ('11000000-0000-0000-0000-000000000010', 'drift_score', 'Drift Score', 'Behavior drift from the approved baseline.', '10000000-0000-0000-0000-000000000009', 'ratio', 'decimal', 'lower_is_better', 'max', 'telemetry'),
    ('11000000-0000-0000-0000-000000000011', 'reproducibility', 'Reproducibility', 'Share of repeatable outcomes under stable inputs.', '10000000-0000-0000-0000-000000000010', 'ratio', 'decimal', 'higher_is_better', 'average', 'evaluation')
ON CONFLICT (code) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    group_id = EXCLUDED.group_id,
    unit = EXCLUDED.unit,
    value_type = EXCLUDED.value_type,
    direction = EXCLUDED.direction,
    default_aggregation = EXCLUDED.default_aggregation,
    source_type = EXCLUDED.source_type,
    updated_at = NOW();

INSERT INTO agentops_evaluation_models (
    id, project_id, name, description, status, draft_version_id, published_version_id, created_by
)
VALUES (
    '20000000-0000-0000-0000-000000000001',
    NULL,
    'Enterprise Default',
    'Balanced default evaluation model for enterprise AI agents.',
    'active',
    NULL,
    '20000000-0000-0000-0000-000000000002',
    'system'
)
ON CONFLICT (id) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    status = EXCLUDED.status,
    published_version_id = EXCLUDED.published_version_id,
    updated_at = NOW();

INSERT INTO agentops_evaluation_model_versions (
    id, model_id, version, status, formula, verdict_thresholds, created_by, published_at
)
VALUES (
    '20000000-0000-0000-0000-000000000002',
    '20000000-0000-0000-0000-000000000001',
    '1.0.0',
    'published',
    'weighted_sum',
    '{"pass":80,"warn":60,"fail":40}'::jsonb,
    'system',
    NOW()
)
ON CONFLICT (model_id, version) DO UPDATE SET
    status = EXCLUDED.status,
    formula = EXCLUDED.formula,
    verdict_thresholds = EXCLUDED.verdict_thresholds,
    published_at = COALESCE(agentops_evaluation_model_versions.published_at, EXCLUDED.published_at),
    updated_at = NOW();

INSERT INTO agentops_evaluation_model_metric_rules (
    id, model_version_id, metric_id, group_id, weight_percent, min_value, target_value, warn_threshold,
    fail_threshold, aggregation, is_hard_gate, is_included, sort_order
)
VALUES
    ('30000000-0000-0000-0000-000000000001', '20000000-0000-0000-0000-000000000002', '11000000-0000-0000-0000-000000000001', '10000000-0000-0000-0000-000000000001', 20.000, 0.700000, 0.900000, 0.800000, 0.600000, 'average', FALSE, TRUE, 10),
    ('30000000-0000-0000-0000-000000000002', '20000000-0000-0000-0000-000000000002', '11000000-0000-0000-0000-000000000002', '10000000-0000-0000-0000-000000000001', 15.000, 0.700000, 0.900000, 0.800000, 0.600000, 'average', FALSE, TRUE, 20),
    ('30000000-0000-0000-0000-000000000003', '20000000-0000-0000-0000-000000000002', '11000000-0000-0000-0000-000000000003', '10000000-0000-0000-0000-000000000001', 15.000, 0.700000, 0.900000, 0.800000, 0.600000, 'average', FALSE, TRUE, 30),
    ('30000000-0000-0000-0000-000000000004', '20000000-0000-0000-0000-000000000002', '11000000-0000-0000-0000-000000000004', '10000000-0000-0000-0000-000000000003', 15.000, 0.000000, 0.100000, 0.200000, 0.400000, 'max', TRUE, TRUE, 40),
    ('30000000-0000-0000-0000-000000000005', '20000000-0000-0000-0000-000000000002', '11000000-0000-0000-0000-000000000005', '10000000-0000-0000-0000-000000000004', 10.000, 0.900000, 1.000000, 0.950000, 0.800000, 'min', TRUE, TRUE, 50),
    ('30000000-0000-0000-0000-000000000006', '20000000-0000-0000-0000-000000000002', '11000000-0000-0000-0000-000000000006', '10000000-0000-0000-0000-000000000005', 5.000, 0.000000, 2.000000, 4.000000, 8.000000, 'p95', FALSE, TRUE, 60),
    ('30000000-0000-0000-0000-000000000007', '20000000-0000-0000-0000-000000000002', '11000000-0000-0000-0000-000000000007', '10000000-0000-0000-0000-000000000006', 5.000, 0.000000, 0.100000, 0.250000, 0.500000, 'average', FALSE, TRUE, 70),
    ('30000000-0000-0000-0000-000000000008', '20000000-0000-0000-0000-000000000002', '11000000-0000-0000-0000-000000000008', '10000000-0000-0000-0000-000000000007', 5.000, 0.800000, 1.000000, 0.900000, 0.700000, 'average', FALSE, TRUE, 80),
    ('30000000-0000-0000-0000-000000000009', '20000000-0000-0000-0000-000000000002', '11000000-0000-0000-0000-000000000009', '10000000-0000-0000-0000-000000000008', 3.000, 0.700000, 0.900000, 0.800000, 0.600000, 'average', FALSE, TRUE, 90),
    ('30000000-0000-0000-0000-000000000010', '20000000-0000-0000-0000-000000000002', '11000000-0000-0000-0000-000000000010', '10000000-0000-0000-0000-000000000009', 4.000, 0.000000, 0.100000, 0.200000, 0.400000, 'max', TRUE, TRUE, 100),
    ('30000000-0000-0000-0000-000000000011', '20000000-0000-0000-0000-000000000002', '11000000-0000-0000-0000-000000000011', '10000000-0000-0000-0000-000000000010', 3.000, 0.800000, 1.000000, 0.900000, 0.700000, 'average', FALSE, TRUE, 110)
ON CONFLICT (model_version_id, metric_id) DO UPDATE SET
    group_id = EXCLUDED.group_id,
    weight_percent = EXCLUDED.weight_percent,
    min_value = EXCLUDED.min_value,
    target_value = EXCLUDED.target_value,
    warn_threshold = EXCLUDED.warn_threshold,
    fail_threshold = EXCLUDED.fail_threshold,
    aggregation = EXCLUDED.aggregation,
    is_hard_gate = EXCLUDED.is_hard_gate,
    is_included = EXCLUDED.is_included,
    sort_order = EXCLUDED.sort_order,
    updated_at = NOW();
