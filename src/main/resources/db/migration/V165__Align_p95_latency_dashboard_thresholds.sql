-- Align p95 latency thresholds with the AgentOps metric detail dashboard.
-- Target: 3.0s, warning: 3.5s, critical: 5.0s.
UPDATE agentops_metric_definitions
SET
    pass_threshold = 3.000000,
    warn_threshold = 3.500000,
    fail_threshold = 5.000000,
    default_aggregation = 'p95',
    updated_at = NOW(),
    changed_by = 'agentops-p95-latency-dashboard'
WHERE code = 'p95_latency_sec';

UPDATE agentops_metric_threshold_profiles
SET
    pass_threshold = 3.000000,
    warn_threshold = 3.500000,
    fail_threshold = 5.000000,
    updated_at = NOW()
WHERE metric_id IN (
    SELECT id
    FROM agentops_metric_definitions
    WHERE code = 'p95_latency_sec'
);
