INSERT INTO agentops_evaluation_domains (id, code, name, description, parent_code, sort_order, status)
VALUES
    ('92000000-0000-0000-0000-000000000108', 'customer-support', 'Customer Support', 'Customer-facing support agents, dialog quality, refund, delivery and escalation scenarios.', NULL, 25, 'active'),
    ('92000000-0000-0000-0000-000000000109', 'finance', 'Finance', 'Financial analysis, billing, cost, risk and revenue-impact agent scenarios.', NULL, 35, 'active'),
    ('92000000-0000-0000-0000-000000000110', 'qa', 'QA', 'General QA agents and quality engineering workflows outside the TMS-specific domain.', NULL, 22, 'active')
ON CONFLICT (code) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    parent_code = EXCLUDED.parent_code,
    sort_order = EXCLUDED.sort_order,
    status = EXCLUDED.status,
    updated_at = NOW();

UPDATE agentops_evaluation_models
SET domain_code = 'customer-support',
    profile_code = COALESCE(NULLIF(profile_code, ''), 'support-quality'),
    last_changed_by = COALESCE(last_changed_by, created_by, 'system'),
    updated_at = NOW()
WHERE id = '41000000-0000-0000-0000-000000000001';

UPDATE agentops_evaluation_models
SET domain_code = 'customer-support',
    profile_code = COALESCE(NULLIF(profile_code, ''), 'prod-customer-support-v2'),
    last_changed_by = COALESCE(last_changed_by, created_by, 'system'),
    updated_at = NOW()
WHERE id = '91000000-0000-0000-0000-000000000001';
