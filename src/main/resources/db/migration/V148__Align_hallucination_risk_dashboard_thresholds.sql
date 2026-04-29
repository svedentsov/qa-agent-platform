-- Align Hallucination Risk thresholds with the operational risk dashboard.
-- Target: 5%, warning: 10%, critical/hard gate: 15%.
UPDATE agentops_metric_definitions
SET
    pass_threshold = 0.050000,
    warn_threshold = 0.100000,
    fail_threshold = 0.150000,
    default_hard_gate = TRUE,
    updated_at = NOW(),
    changed_by = 'agentops-hallucination-risk-dashboard'
WHERE code = 'hallucination_risk';

UPDATE agentops_metric_threshold_profiles
SET
    pass_threshold = 0.050000,
    warn_threshold = 0.100000,
    fail_threshold = 0.150000,
    hard_gate = TRUE,
    updated_at = NOW()
WHERE metric_id IN (
    SELECT id
    FROM agentops_metric_definitions
    WHERE code = 'hallucination_risk'
)
AND profile_code IN ('prod-quality', 'release-readiness', 'enterprise-evaluation', 'security-critical');
