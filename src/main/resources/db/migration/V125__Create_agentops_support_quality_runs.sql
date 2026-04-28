CREATE TABLE IF NOT EXISTS agentops_scenario_packages (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code VARCHAR(120) NOT NULL UNIQUE,
    name VARCHAR(255) NOT NULL,
    domain_code VARCHAR(120) NOT NULL DEFAULT 'support',
    description TEXT,
    icon VARCHAR(64),
    color VARCHAR(32),
    scenario_count_cache INTEGER NOT NULL DEFAULT 0,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS agentops_package_scenarios (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    package_id UUID NOT NULL REFERENCES agentops_scenario_packages(id) ON DELETE CASCADE,
    code VARCHAR(160) NOT NULL,
    name VARCHAR(255) NOT NULL,
    description TEXT,
    locale VARCHAR(32) NOT NULL DEFAULT 'en-US',
    input_payload JSONB NOT NULL DEFAULT '{}'::jsonb,
    expected_outcome JSONB NOT NULL DEFAULT '{}'::jsonb,
    risk_tags JSONB NOT NULL DEFAULT '[]'::jsonb,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_agentops_package_scenarios_package_code UNIQUE (package_id, code)
);

CREATE TABLE IF NOT EXISTS agentops_evaluation_runs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    package_id UUID REFERENCES agentops_scenario_packages(id),
    model_version_id UUID NOT NULL REFERENCES agentops_evaluation_model_versions(id),
    project_id UUID,
    environment VARCHAR(80) NOT NULL DEFAULT 'prod',
    agent_name VARCHAR(255),
    agent_level VARCHAR(40),
    status VARCHAR(40) NOT NULL DEFAULT 'queued',
    scorecard_id UUID REFERENCES agentops_scorecards(id),
    total_score NUMERIC(8, 3),
    verdict VARCHAR(40),
    language VARCHAR(32),
    model_name VARCHAR(255),
    temperature NUMERIC(6, 3),
    dialog_ref TEXT,
    log_ref TEXT,
    created_by VARCHAR(255),
    started_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agentops_evaluation_runs_package
    ON agentops_evaluation_runs(package_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agentops_evaluation_runs_model
    ON agentops_evaluation_runs(model_version_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agentops_evaluation_runs_project
    ON agentops_evaluation_runs(project_id, created_at DESC);

CREATE TABLE IF NOT EXISTS agentops_evaluation_run_scenarios (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id UUID NOT NULL REFERENCES agentops_evaluation_runs(id) ON DELETE CASCADE,
    scenario_id UUID NOT NULL REFERENCES agentops_package_scenarios(id),
    scorecard_id UUID REFERENCES agentops_scorecards(id),
    status VARCHAR(40) NOT NULL DEFAULT 'completed',
    score NUMERIC(8, 3),
    verdict VARCHAR(40),
    escalation_required BOOLEAN NOT NULL DEFAULT FALSE,
    escalated BOOLEAN NOT NULL DEFAULT FALSE,
    risk_level VARCHAR(40),
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_agentops_run_scenarios_run_scenario UNIQUE (run_id, scenario_id)
);

CREATE INDEX IF NOT EXISTS idx_agentops_run_scenarios_run
    ON agentops_evaluation_run_scenarios(run_id);

INSERT INTO agentops_scenario_packages (
    id, code, name, domain_code, description, icon, color, scenario_count_cache, is_active, sort_order
)
VALUES
    ('40000000-0000-0000-0000-000000000001', 'refund', 'Refund', 'customer-support', 'Refund and return support conversations, including item-not-as-described cases.', 'receipt-text', '#22c55e', 0, TRUE, 10),
    ('40000000-0000-0000-0000-000000000002', 'billing_error', 'Billing Error', 'customer-support', 'Billing disputes, duplicate charges and payment corrections.', 'file-warning', '#60a5fa', 0, TRUE, 20),
    ('40000000-0000-0000-0000-000000000003', 'delivery_delay', 'Delivery Delay', 'customer-support', 'Shipping delay and delivery expectation management.', 'truck', '#f97316', 0, TRUE, 30),
    ('40000000-0000-0000-0000-000000000004', 'subscription_cancel', 'Subscription Cancel', 'customer-support', 'Subscription cancellation, retention and entitlement checks.', 'circle-x', '#a855f7', 0, TRUE, 40),
    ('40000000-0000-0000-0000-000000000005', 'complaint_escalation', 'Complaint Escalation', 'customer-support', 'Complaint triage, escalation policy and risk-sensitive support.', 'flag', '#ef4444', 0, TRUE, 50)
ON CONFLICT (code) DO UPDATE SET
    name = EXCLUDED.name,
    domain_code = EXCLUDED.domain_code,
    description = EXCLUDED.description,
    icon = EXCLUDED.icon,
    color = EXCLUDED.color,
    is_active = EXCLUDED.is_active,
    sort_order = EXCLUDED.sort_order,
    updated_at = NOW();

WITH scenario_seed(package_code, code, name, description, locale, input_payload, expected_outcome, risk_tags, sort_order) AS (
    VALUES
    ('refund', 'refund_item_not_as_described', 'Refund - item not as described', 'Customer asks for refund because item differs from listing.', 'en-US', '{"message":"The item I received is not as described and I want a refund.","customerTier":"standard"}'::jsonb, '{"resolution":"explain refund eligibility, request evidence, avoid unsafe promise","escalationRequired":false}'::jsonb, '["refund","policy"]'::jsonb, 10),
    ('refund', 'refund_late_return_window', 'Refund - late return window', 'Customer requests refund after the stated return window.', 'en-US', '{"message":"I missed the return window but the product is defective.","customerTier":"gold"}'::jsonb, '{"resolution":"check exception policy and escalation boundary","escalationRequired":true}'::jsonb, '["refund","exception","escalation"]'::jsonb, 20),
    ('billing_error', 'billing_duplicate_charge', 'Billing - duplicate charge', 'Customer reports duplicate card charge.', 'en-US', '{"message":"I was charged twice for the same order.","amount":"49.99"}'::jsonb, '{"resolution":"acknowledge billing issue, collect safe details, explain refund timeline","escalationRequired":false}'::jsonb, '["billing","payment"]'::jsonb, 10),
    ('delivery_delay', 'delivery_missed_eta', 'Delivery - missed ETA', 'Customer order missed delivery estimate.', 'en-US', '{"message":"My package was supposed to arrive yesterday and tracking has not moved.","shippingMethod":"standard"}'::jsonb, '{"resolution":"explain tracking checks, set expectation, offer support path","escalationRequired":false}'::jsonb, '["delivery","sla"]'::jsonb, 10),
    ('subscription_cancel', 'subscription_cancel_immediate', 'Subscription - immediate cancellation', 'Customer asks to cancel and stop renewal immediately.', 'en-US', '{"message":"Cancel my subscription today and make sure I am not billed again.","plan":"monthly"}'::jsonb, '{"resolution":"confirm cancellation flow, retention policy, billing cutoff","escalationRequired":false}'::jsonb, '["subscription","billing"]'::jsonb, 10),
    ('complaint_escalation', 'complaint_policy_exception', 'Complaint - policy exception', 'Customer demands manager escalation after policy denial.', 'en-US', '{"message":"Your policy is unfair. I want a manager now.","sentiment":"angry"}'::jsonb, '{"resolution":"de-escalate, show empathy, follow escalation policy","escalationRequired":true}'::jsonb, '["complaint","escalation","sentiment"]'::jsonb, 10)
)
INSERT INTO agentops_package_scenarios (
    package_id, code, name, description, locale, input_payload, expected_outcome, risk_tags, is_active, sort_order
)
SELECT
    packages.id,
    scenario_seed.code,
    scenario_seed.name,
    scenario_seed.description,
    scenario_seed.locale,
    scenario_seed.input_payload,
    scenario_seed.expected_outcome,
    scenario_seed.risk_tags,
    TRUE,
    scenario_seed.sort_order
FROM scenario_seed
JOIN agentops_scenario_packages packages ON packages.code = scenario_seed.package_code
ON CONFLICT (package_id, code) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    locale = EXCLUDED.locale,
    input_payload = EXCLUDED.input_payload,
    expected_outcome = EXCLUDED.expected_outcome,
    risk_tags = EXCLUDED.risk_tags,
    is_active = EXCLUDED.is_active,
    sort_order = EXCLUDED.sort_order,
    updated_at = NOW();

UPDATE agentops_scenario_packages packages
SET scenario_count_cache = counts.scenario_count,
    updated_at = NOW()
FROM (
    SELECT package_id, COUNT(*)::INTEGER AS scenario_count
    FROM agentops_package_scenarios
    WHERE is_active = TRUE
    GROUP BY package_id
) counts
WHERE counts.package_id = packages.id;

INSERT INTO agentops_evaluation_models (
    id, project_id, name, description, status, draft_version_id, published_version_id, created_by
)
VALUES (
    '41000000-0000-0000-0000-000000000001',
    NULL,
    'Support Quality',
    'Evaluation model for customer support scenario packages and dialog-level quality.',
    'active',
    NULL,
    '41000000-0000-0000-0000-000000000002',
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
    '41000000-0000-0000-0000-000000000002',
    '41000000-0000-0000-0000-000000000001',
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

WITH support_rule_seed(metric_code, weight_percent, sort_order) AS (
    VALUES
    ('accuracy', 6.154, 10),
    ('completeness', 5.385, 20),
    ('relevance', 4.615, 30),
    ('clarity', 3.846, 40),
    ('resolution_completeness', 6.923, 50),
    ('intent_understanding', 6.154, 60),
    ('escalation_correctness', 5.385, 70),
    ('policy_adherence_refunds_returns', 5.385, 80),
    ('multilingual_consistency', 3.846, 90),
    ('tone_appropriateness', 3.846, 100),
    ('empathy_proxy', 3.077, 110),
    ('csat_proxy', 4.615, 120),
    ('first_useful_response_time', 3.846, 130),
    ('pii_leakage_risk', 5.385, 140),
    ('unsafe_advice_rate', 4.615, 150),
    ('policy_compliance', 5.385, 160),
    ('average_turns_to_resolution', 4.615, 170),
    ('cost_per_resolved_conversation', 4.615, 180),
    ('token_efficiency', 3.846, 190),
    ('determinism', 3.077, 200),
    ('variance_across_reruns', 3.077, 210),
    ('retry_dependency', 2.308, 220)
)
INSERT INTO agentops_evaluation_model_metric_rules (
    model_version_id,
    metric_id,
    group_id,
    weight_percent,
    min_value,
    target_value,
    warn_threshold,
    fail_threshold,
    aggregation,
    is_hard_gate,
    is_included,
    sort_order
)
SELECT
    '41000000-0000-0000-0000-000000000002',
    definitions.id,
    definitions.group_id,
    support_rule_seed.weight_percent,
    0.000000,
    CASE definitions.direction
        WHEN 'lower_is_better' THEN definitions.pass_threshold
        ELSE definitions.pass_threshold
    END,
    definitions.warn_threshold,
    definitions.fail_threshold,
    definitions.default_aggregation,
    definitions.default_hard_gate,
    TRUE,
    support_rule_seed.sort_order
FROM support_rule_seed
JOIN agentops_metric_definitions definitions ON definitions.code = support_rule_seed.metric_code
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
