UPDATE agentops_metric_definitions
SET formula = CASE code
        WHEN 'p50_latency_sec' THEN 'percentile(latency_sec, 50)'
        WHEN 'p99_latency_sec' THEN 'percentile(latency_sec, 99)'
        ELSE formula
    END,
    formula_config = jsonb_set(
        formula_config,
        '{expression}',
        to_jsonb(
            CASE code
                WHEN 'p50_latency_sec' THEN 'percentile(latency_sec, 50)'
                WHEN 'p99_latency_sec' THEN 'percentile(latency_sec, 99)'
            END
        ),
        TRUE
    ),
    signal_source = 'latency_sec',
    changed_by = 'system',
    updated_at = NOW()
WHERE code IN ('p50_latency_sec', 'p99_latency_sec');

DELETE FROM agentops_raw_signal_metric_links links
USING agentops_metric_definitions metrics,
      agentops_raw_signals signals
WHERE links.metric_id = metrics.id
  AND links.signal_id = signals.id
  AND metrics.code IN ('p50_latency_sec', 'p99_latency_sec')
  AND signals.code = 'latency_ms';

INSERT INTO agentops_raw_signal_metric_links (
    signal_id,
    metric_id,
    role,
    confidence
)
SELECT
    signals.id,
    metrics.id,
    'primary',
    0.950
FROM agentops_metric_definitions metrics
JOIN agentops_raw_signals signals ON signals.code = 'latency_sec'
WHERE metrics.code IN ('p50_latency_sec', 'p99_latency_sec')
ON CONFLICT (signal_id, metric_id, role) DO UPDATE SET
    confidence = EXCLUDED.confidence;
