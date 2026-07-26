WITH signal_seed (
    id, code, display_name, description, formula_config
) AS (
    VALUES (
        '60000000-0000-0000-0000-000000000455'::uuid,
        'failed_runs',
        'Неуспешные запуски',
        'Количество неуспешных запусков, определённое по фактическому статусу выполнения.',
        '{"operator":"failure_status_flag","valueType":"number"}'::jsonb
    )
)
INSERT INTO agentops_raw_signals (
    id, code, display_name, category, source_id, data_type, unit, frequency, is_required,
    description, owner, domains, derived_signal_codes, source_signal_codes, formula, formula_config,
    sample_values, quality_status, missing_rate, freshness_seconds, volume_7d, volume_24h,
    volume_7d_avg, duplicate_rate, volume_delta_percent, signal_type, status, last_seen_at,
    quality_thresholds, changed_by
)
SELECT
    signal_seed.id,
    signal_seed.code,
    signal_seed.display_name,
    'execution_reliability',
    sources.id,
    'number',
    'count',
    'per_run',
    FALSE,
    signal_seed.description,
    'agent-observability',
    '["Reliability"]'::jsonb,
    '["error_rate"]'::jsonb,
    '[]'::jsonb,
    NULL,
    signal_seed.formula_config,
    '[]'::jsonb,
    'unknown',
    0.000000,
    NULL,
    NULL,
    NULL,
    NULL,
    0.000000,
    NULL,
    'raw',
    'active',
    NULL,
    '{
      "missingRateWarning": 0.0002,
      "missingRateCritical": 0.0050,
      "freshnessWarningSeconds": 300,
      "freshnessCriticalSeconds": 900,
      "volumeDeltaWarningPercent": 20
    }'::jsonb,
    'runtime-formula-operand-alignment'
FROM signal_seed
JOIN agentops_signal_sources sources ON sources.code = 'tool_execution_traces'
ON CONFLICT (code) DO UPDATE SET
    display_name = EXCLUDED.display_name,
    category = EXCLUDED.category,
    source_id = EXCLUDED.source_id,
    data_type = EXCLUDED.data_type,
    unit = EXCLUDED.unit,
    frequency = EXCLUDED.frequency,
    is_required = EXCLUDED.is_required,
    description = EXCLUDED.description,
    owner = EXCLUDED.owner,
    domains = EXCLUDED.domains,
    derived_signal_codes = EXCLUDED.derived_signal_codes,
    formula_config = EXCLUDED.formula_config,
    signal_type = EXCLUDED.signal_type,
    status = EXCLUDED.status,
    changed_by = EXCLUDED.changed_by,
    updated_at = NOW();

UPDATE agentops_raw_signals
SET formula_config = '{"operator":"payload_value","keys":["retryCount","retry_count","toolRetries","tool_retries"],"valueType":"number"}'::jsonb,
    changed_by = 'runtime-formula-operand-alignment',
    updated_at = NOW()
WHERE code = 'retry_count';

WITH formula_seed(metric_code, expression) AS (
    VALUES
        ('error_rate', 'failed_runs / total_runs'),
        ('retry_rate', 'retry_count / runs'),
        ('timeout_rate', 'timeout_count / runs'),
        ('tool_error_rate', 'tool_error_count / tool_call_count'),
        ('tool_result_usage', 'answers_using_tool_result / tool_call_count'),
        ('tool_retry_rate', 'tool_retries / tool_call_count'),
        ('tool_schema_adherence', 'valid_tool_args / tool_call_count'),
        ('tool_success_rate', 'successful_tool_calls / tool_call_count'),
        ('unnecessary_tool_call_rate', 'unnecessary_calls / tool_call_count')
)
UPDATE agentops_metric_definitions metrics
SET formula = formula_seed.expression,
    formula_config = COALESCE(metrics.formula_config, '{}'::jsonb)
            || jsonb_build_object('expression', formula_seed.expression),
    changed_by = 'runtime-formula-operand-alignment',
    updated_at = NOW()
FROM formula_seed
WHERE metrics.code = formula_seed.metric_code;

INSERT INTO agentops_raw_signal_metric_links (signal_id, metric_id, role, confidence)
SELECT
    signals.id,
    metrics.id,
    'primary',
    0.990
FROM agentops_raw_signals signals
JOIN agentops_metric_definitions metrics ON metrics.code = 'error_rate'
WHERE signals.code = 'failed_runs'
ON CONFLICT (signal_id, metric_id, role) DO UPDATE SET
    confidence = EXCLUDED.confidence;
