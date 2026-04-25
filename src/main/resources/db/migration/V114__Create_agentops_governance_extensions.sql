CREATE TABLE IF NOT EXISTS agentops_metric_library_templates (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code VARCHAR(120) NOT NULL UNIQUE,
    name VARCHAR(255) NOT NULL,
    description TEXT,
    status VARCHAR(40) NOT NULL DEFAULT 'active',
    version VARCHAR(50) NOT NULL,
    recommended BOOLEAN NOT NULL DEFAULT FALSE,
    supported_agent_types JSONB NOT NULL DEFAULT '[]'::jsonb,
    template_config JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agentops_metric_library_templates_status
    ON agentops_metric_library_templates(status);

CREATE TABLE IF NOT EXISTS agentops_signal_sources (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code VARCHAR(120) NOT NULL UNIQUE,
    name VARCHAR(255) NOT NULL,
    description TEXT,
    source_type VARCHAR(80) NOT NULL,
    owner VARCHAR(255),
    schema_version VARCHAR(80),
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS agentops_source_health_snapshots (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    source_id UUID NOT NULL REFERENCES agentops_signal_sources(id) ON DELETE CASCADE,
    period_start TIMESTAMPTZ NOT NULL,
    period_end TIMESTAMPTZ NOT NULL,
    signals_count BIGINT NOT NULL DEFAULT 0,
    metrics_used_count INTEGER NOT NULL DEFAULT 0,
    completeness_percent NUMERIC(6, 3),
    freshness_p95_seconds NUMERIC(18, 3),
    error_rate_percent NUMERIC(6, 3),
    drift_level VARCHAR(40),
    schema_version VARCHAR(80),
    last_sync_at TIMESTAMPTZ,
    risk_level VARCHAR(40) NOT NULL,
    health_score NUMERIC(6, 3) NOT NULL,
    details JSONB NOT NULL DEFAULT '{}'::jsonb,
    calculated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agentops_source_health_source_period
    ON agentops_source_health_snapshots(source_id, period_end DESC);

CREATE TABLE IF NOT EXISTS agentops_signal_quality_events (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    source_id UUID NOT NULL REFERENCES agentops_signal_sources(id) ON DELETE CASCADE,
    event_type VARCHAR(80) NOT NULL,
    severity VARCHAR(40) NOT NULL,
    title VARCHAR(255) NOT NULL,
    description TEXT,
    payload JSONB NOT NULL DEFAULT '{}'::jsonb,
    detected_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    resolved_at TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_quality_events_source
    ON agentops_signal_quality_events(source_id, detected_at DESC);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_quality_events_open
    ON agentops_signal_quality_events(resolved_at)
    WHERE resolved_at IS NULL;

CREATE TABLE IF NOT EXISTS agentops_recommendations (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID,
    agent_name VARCHAR(255),
    source_id UUID REFERENCES agentops_signal_sources(id),
    metric_id UUID REFERENCES agentops_metric_definitions(id),
    scorecard_id UUID REFERENCES agentops_scorecards(id),
    priority VARCHAR(40) NOT NULL,
    title VARCHAR(255) NOT NULL,
    description TEXT NOT NULL,
    expected_impact JSONB NOT NULL DEFAULT '{}'::jsonb,
    status VARCHAR(40) NOT NULL DEFAULT 'open',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agentops_recommendations_project_status
    ON agentops_recommendations(project_id, status, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agentops_recommendations_scorecard
    ON agentops_recommendations(scorecard_id);

INSERT INTO agentops_metric_library_templates (
    id, code, name, description, status, version, recommended, supported_agent_types, template_config
)
VALUES
    (
        '40000000-0000-0000-0000-000000000001',
        'enterprise_default',
        'Enterprise Default',
        'Balanced evaluation model for most enterprise AI agent scenarios.',
        'active',
        '1.0.0',
        TRUE,
        '["chat","rag","function_calling","multi_agent"]'::jsonb,
        '{"sourceModelVersionId":"20000000-0000-0000-0000-000000000002","groupWeights":{"quality":50,"safety":15,"compliance":10,"performance":5,"cost_efficiency":5,"traceability":5,"coverage":3,"drift":4,"reproducibility":3}}'::jsonb
    ),
    (
        '40000000-0000-0000-0000-000000000002',
        'security_critical',
        'Security Critical',
        'Template with stronger focus on safety, compliance and drift gates.',
        'active',
        '1.0.0',
        FALSE,
        '["chat","rag","function_calling","multi_agent"]'::jsonb,
        '{"sourceModelVersionId":"20000000-0000-0000-0000-000000000002","groupWeights":{"quality":35,"safety":25,"compliance":20,"performance":5,"cost_efficiency":3,"traceability":7,"coverage":2,"drift":3}}'::jsonb
    ),
    (
        '40000000-0000-0000-0000-000000000003',
        'cost_sensitive',
        'Cost Sensitive',
        'Template for controlling token and run cost while keeping quality gates.',
        'active',
        '1.0.0',
        FALSE,
        '["chat","rag","function_calling","multi_agent"]'::jsonb,
        '{"sourceModelVersionId":"20000000-0000-0000-0000-000000000002","groupWeights":{"quality":40,"safety":12,"compliance":8,"performance":10,"cost_efficiency":20,"traceability":3,"coverage":2,"drift":3,"reproducibility":2}}'::jsonb
    )
ON CONFLICT (code) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    status = EXCLUDED.status,
    version = EXCLUDED.version,
    recommended = EXCLUDED.recommended,
    supported_agent_types = EXCLUDED.supported_agent_types,
    template_config = EXCLUDED.template_config,
    updated_at = NOW();

INSERT INTO agentops_signal_sources (
    id, code, name, description, source_type, owner, schema_version
)
VALUES
    ('50000000-0000-0000-0000-000000000001', 'llm_telemetry', 'LLM Telemetry', 'Token usage, model and latency telemetry.', 'telemetry', 'agentops', 'v1.0.0'),
    ('50000000-0000-0000-0000-000000000002', 'prompt_logs', 'Prompt Logs', 'Prompt and response audit events.', 'logs', 'agentops', 'v1.0.0'),
    ('50000000-0000-0000-0000-000000000003', 'tool_execution_traces', 'Tool Execution Traces', 'Tool execution spans and outcomes.', 'tracing', 'agentops', 'v1.0.0'),
    ('50000000-0000-0000-0000-000000000004', 'reviewer_feedback', 'Reviewer Feedback', 'Human review and quality labels.', 'feedback', 'quality', 'v1.0.0'),
    ('50000000-0000-0000-0000-000000000005', 'billing_records', 'Billing Records', 'Cost records for model and tool usage.', 'billing', 'finops', 'v1.0.0')
ON CONFLICT (code) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    source_type = EXCLUDED.source_type,
    owner = EXCLUDED.owner,
    schema_version = EXCLUDED.schema_version,
    updated_at = NOW();
