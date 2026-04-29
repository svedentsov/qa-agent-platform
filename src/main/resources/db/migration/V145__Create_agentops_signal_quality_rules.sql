CREATE TABLE IF NOT EXISTS agentops_signal_quality_rule_groups (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code VARCHAR(120) NOT NULL UNIQUE,
    name VARCHAR(255) NOT NULL,
    description TEXT,
    sort_order INTEGER NOT NULL DEFAULT 0,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS agentops_signal_quality_rules (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code VARCHAR(160) NOT NULL UNIQUE,
    name VARCHAR(255) NOT NULL,
    description TEXT,
    signal_code VARCHAR(160) NOT NULL,
    condition_type VARCHAR(80) NOT NULL,
    condition_config JSONB NOT NULL DEFAULT '{}'::jsonb,
    severity VARCHAR(40) NOT NULL,
    action VARCHAR(80) NOT NULL,
    domain VARCHAR(120) NOT NULL,
    group_id UUID REFERENCES agentops_signal_quality_rule_groups(id) ON DELETE SET NULL,
    metric_codes JSONB NOT NULL DEFAULT '[]'::jsonb,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    last_triggered_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    changed_by VARCHAR(255),
    CONSTRAINT chk_agentops_signal_quality_rules_severity
        CHECK (severity IN ('critical', 'medium', 'low')),
    CONSTRAINT chk_agentops_signal_quality_rules_action
        CHECK (action IN ('block_metric_calculation', 'reduce_confidence')),
    CONSTRAINT chk_agentops_signal_quality_rules_condition
        CHECK (condition_type IN ('must_be_present', 'gte', 'lte_signal', 'matches_model_pricing', 'conditional_present'))
);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_quality_rules_signal
    ON agentops_signal_quality_rules(signal_code);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_quality_rules_enabled
    ON agentops_signal_quality_rules(enabled);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_quality_rules_domain
    ON agentops_signal_quality_rules(domain);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_quality_rules_metric_codes_gin
    ON agentops_signal_quality_rules USING GIN(metric_codes);

CREATE TABLE IF NOT EXISTS agentops_signal_quality_profiles (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code VARCHAR(120) NOT NULL UNIQUE,
    name VARCHAR(255) NOT NULL,
    description TEXT,
    rule_codes JSONB NOT NULL DEFAULT '[]'::jsonb,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS agentops_signal_quality_checks (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id UUID NOT NULL,
    scorecard_id UUID REFERENCES agentops_scorecards(id) ON DELETE SET NULL,
    profile_code VARCHAR(120),
    status VARCHAR(40) NOT NULL,
    metric_calculation_status VARCHAR(80) NOT NULL,
    severity_counts JSONB NOT NULL DEFAULT '{"critical":0,"medium":0,"low":0}'::jsonb,
    context JSONB NOT NULL DEFAULT '{}'::jsonb,
    started_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    completed_at TIMESTAMPTZ,
    created_by VARCHAR(255),
    CONSTRAINT chk_agentops_signal_quality_checks_status
        CHECK (status IN ('passed', 'failed')),
    CONSTRAINT chk_agentops_signal_quality_checks_metric_status
        CHECK (metric_calculation_status IN ('allowed', 'blocked', 'confidence_reduced'))
);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_quality_checks_run
    ON agentops_signal_quality_checks(run_id, completed_at DESC);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_quality_checks_status
    ON agentops_signal_quality_checks(status, metric_calculation_status);

CREATE TABLE IF NOT EXISTS agentops_signal_quality_violations (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    check_id UUID NOT NULL REFERENCES agentops_signal_quality_checks(id) ON DELETE CASCADE,
    rule_id UUID REFERENCES agentops_signal_quality_rules(id) ON DELETE SET NULL,
    rule_code VARCHAR(160) NOT NULL,
    rule_name VARCHAR(255),
    signal_code VARCHAR(160) NOT NULL,
    severity VARCHAR(40) NOT NULL,
    action VARCHAR(80) NOT NULL,
    actual_value JSONB NOT NULL DEFAULT 'null'::jsonb,
    expected_value JSONB NOT NULL DEFAULT 'null'::jsonb,
    message TEXT NOT NULL,
    metric_codes JSONB NOT NULL DEFAULT '[]'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_quality_violations_check
    ON agentops_signal_quality_violations(check_id, created_at);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_quality_violations_rule
    ON agentops_signal_quality_violations(rule_code);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_quality_violations_signal
    ON agentops_signal_quality_violations(signal_code);

INSERT INTO agentops_signal_quality_rule_groups (
    id, code, name, description, sort_order, enabled
)
VALUES
    ('70000000-0000-0000-0000-000000000001'::uuid, 'performance', 'Performance', 'Latency and runtime performance signals.', 10, TRUE),
    ('70000000-0000-0000-0000-000000000002'::uuid, 'usage', 'Usage', 'Token and usage accounting signals.', 20, TRUE),
    ('70000000-0000-0000-0000-000000000003'::uuid, 'finance', 'Finance', 'Cost and pricing consistency signals.', 30, TRUE),
    ('70000000-0000-0000-0000-000000000004'::uuid, 'answer_quality', 'Answer Quality', 'Claims, citations and response quality signals.', 40, TRUE),
    ('70000000-0000-0000-0000-000000000005'::uuid, 'tooling', 'Tooling', 'Tool call and tool error consistency signals.', 50, TRUE),
    ('70000000-0000-0000-0000-000000000006'::uuid, 'governance', 'Governance', 'Review and policy governance signals.', 60, TRUE),
    ('70000000-0000-0000-0000-000000000007'::uuid, 'traceability', 'Traceability', 'Requirement and evidence link signals.', 70, TRUE),
    ('70000000-0000-0000-0000-000000000008'::uuid, 'regression', 'Regression', 'Baseline and regression comparison signals.', 80, TRUE)
ON CONFLICT (code) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    sort_order = EXCLUDED.sort_order,
    enabled = EXCLUDED.enabled,
    updated_at = NOW();

WITH rule_seed (
    id, code, name, description, signal_code, condition_type, condition_config,
    severity, action, domain, group_code, metric_codes
) AS (
    VALUES
    ('71000000-0000-0000-0000-000000000001'::uuid, 'latency_ms_present', 'latency_ms must be present', 'End-to-end latency must exist before performance metric calculation.', 'latency_ms', 'must_be_present',
     '{}'::jsonb, 'critical', 'block_metric_calculation', 'performance', 'performance', '["p50_latency_sec","p95_latency_sec","p99_latency_sec"]'::jsonb),
    ('71000000-0000-0000-0000-000000000002'::uuid, 'prompt_tokens_non_negative', 'prompt_tokens must be non-negative', 'Prompt token count cannot be negative.', 'prompt_tokens', 'gte',
     '{"threshold":0}'::jsonb, 'low', 'reduce_confidence', 'usage', 'usage', '["input_tokens_per_run","token_waste_rate"]'::jsonb),
    ('71000000-0000-0000-0000-000000000003'::uuid, 'completion_tokens_non_negative', 'completion_tokens must be non-negative', 'Completion token count cannot be negative.', 'completion_tokens', 'gte',
     '{"threshold":0}'::jsonb, 'low', 'reduce_confidence', 'usage', 'usage', '["output_tokens_per_run","token_waste_rate"]'::jsonb),
    ('71000000-0000-0000-0000-000000000004'::uuid, 'cost_per_run_matches_model_pricing', 'cost_per_run must match model pricing', 'Run cost must match token counts and configured model pricing.', 'cost_per_run', 'matches_model_pricing',
     '{"promptTokensSignal":"prompt_tokens","completionTokensSignal":"completion_tokens","pricingSignal":"model_pricing","tolerancePercent":10}'::jsonb,
     'medium', 'reduce_confidence', 'finance', 'finance', '["cost_per_run_usd","budget_usage_percent"]'::jsonb),
    ('71000000-0000-0000-0000-000000000005'::uuid, 'citation_count_lte_answer_claim_count', 'citation_count cannot exceed answer_claim_count', 'Citation count must not exceed the number of answer claims.', 'citation_count', 'lte_signal',
     '{"otherSignal":"answer_claim_count"}'::jsonb, 'critical', 'block_metric_calculation', 'answer_quality', 'answer_quality', '["citation_coverage","citation_faithfulness","source_attribution_accuracy"]'::jsonb),
    ('71000000-0000-0000-0000-000000000006'::uuid, 'tool_error_count_lte_tool_call_count', 'tool_error_count cannot exceed tool_call_count', 'Failed tool calls cannot exceed total tool calls.', 'tool_error_count', 'lte_signal',
     '{"otherSignal":"tool_call_count"}'::jsonb, 'medium', 'reduce_confidence', 'tooling', 'tooling', '["tool_success_rate","tool_schema_adherence"]'::jsonb),
    ('71000000-0000-0000-0000-000000000007'::uuid, 'reviewer_decision_present_for_critical', 'reviewer_decision required for critical scenarios', 'Critical scenarios require a reviewer decision signal.', 'reviewer_decision', 'conditional_present',
     '{"when":{"contextKey":"scenarioCritical","equals":true}}'::jsonb, 'critical', 'block_metric_calculation', 'governance', 'governance', '["review_acceptance_rate","human_override_rate"]'::jsonb),
    ('71000000-0000-0000-0000-000000000008'::uuid, 'requirement_link_count_present_for_tms', 'requirement_link_count required for TMS scenarios', 'TMS scenarios require requirement traceability links.', 'requirement_link_count', 'conditional_present',
     '{"when":{"contextKey":"scenarioType","equals":"tms"}}'::jsonb, 'medium', 'reduce_confidence', 'traceability', 'traceability', '["requirement_coverage","evidence_link_coverage","traceability_completeness"]'::jsonb),
    ('71000000-0000-0000-0000-000000000009'::uuid, 'baseline_diff_score_present_for_regression', 'baseline_diff_score required for regression evaluation', 'Regression validation requires a baseline diff score.', 'baseline_diff_score', 'conditional_present',
     '{"when":{"contextKey":"validationType","equals":"regression"}}'::jsonb, 'medium', 'reduce_confidence', 'regression', 'regression', '["behavioral_drift_rate","determinism"]'::jsonb)
)
INSERT INTO agentops_signal_quality_rules (
    id, code, name, description, signal_code, condition_type, condition_config,
    severity, action, domain, group_id, metric_codes, enabled, changed_by
)
SELECT
    rule_seed.id,
    rule_seed.code,
    rule_seed.name,
    rule_seed.description,
    rule_seed.signal_code,
    rule_seed.condition_type,
    rule_seed.condition_config,
    rule_seed.severity,
    rule_seed.action,
    rule_seed.domain,
    groups.id,
    rule_seed.metric_codes,
    TRUE,
    'agentops-signal-quality-seed'
FROM rule_seed
LEFT JOIN agentops_signal_quality_rule_groups groups ON groups.code = rule_seed.group_code
ON CONFLICT (code) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    signal_code = EXCLUDED.signal_code,
    condition_type = EXCLUDED.condition_type,
    condition_config = EXCLUDED.condition_config,
    severity = EXCLUDED.severity,
    action = EXCLUDED.action,
    domain = EXCLUDED.domain,
    group_id = EXCLUDED.group_id,
    metric_codes = EXCLUDED.metric_codes,
    enabled = EXCLUDED.enabled,
    changed_by = EXCLUDED.changed_by,
    updated_at = NOW();

INSERT INTO agentops_signal_quality_profiles (
    id, code, name, description, rule_codes, enabled
)
VALUES
    ('72000000-0000-0000-0000-000000000001'::uuid, 'default', 'Default Signal Quality', 'Default quality profile for AgentOps metric calculation.',
     '["latency_ms_present","prompt_tokens_non_negative","completion_tokens_non_negative","cost_per_run_matches_model_pricing","citation_count_lte_answer_claim_count","tool_error_count_lte_tool_call_count","reviewer_decision_present_for_critical","requirement_link_count_present_for_tms","baseline_diff_score_present_for_regression"]'::jsonb, TRUE),
    ('72000000-0000-0000-0000-000000000002'::uuid, 'support-quality', 'Support Quality', 'Quality profile for support agent evaluation runs.',
     '["latency_ms_present","prompt_tokens_non_negative","completion_tokens_non_negative","cost_per_run_matches_model_pricing","citation_count_lte_answer_claim_count","tool_error_count_lte_tool_call_count","reviewer_decision_present_for_critical"]'::jsonb, TRUE),
    ('72000000-0000-0000-0000-000000000003'::uuid, 'release-readiness', 'Release Readiness', 'Quality profile for release and regression checks.',
     '["latency_ms_present","prompt_tokens_non_negative","completion_tokens_non_negative","cost_per_run_matches_model_pricing","citation_count_lte_answer_claim_count","tool_error_count_lte_tool_call_count","requirement_link_count_present_for_tms","baseline_diff_score_present_for_regression"]'::jsonb, TRUE)
ON CONFLICT (code) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    rule_codes = EXCLUDED.rule_codes,
    enabled = EXCLUDED.enabled,
    updated_at = NOW();
