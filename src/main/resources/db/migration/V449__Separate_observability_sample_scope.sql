INSERT INTO agentops_raw_signals (
    id, code, display_name, category, source_id, data_type, unit, frequency, is_required,
    description, owner, domains, derived_signal_codes, source_signal_codes, formula, formula_config,
    sample_values, quality_status, missing_rate, freshness_seconds, volume_7d, volume_24h,
    volume_7d_avg, duplicate_rate, volume_delta_percent, signal_type, status, last_seen_at,
    quality_thresholds, changed_by
)
SELECT
    '60000000-0000-0000-0000-000000000487'::uuid,
    'evaluated_runs',
    'Запуски в trace-выборке',
    'runtime_observability',
    sources.id,
    'number',
    'count',
    'per_run',
    FALSE,
    'Общее количество запусков в агрегированной trace-выборке. Не используется как число текущих LLM-вызовов.',
    'agent-observability',
    '["Reliability","Traceability","Reproducibility"]'::jsonb,
    '[]'::jsonb,
    '[]'::jsonb,
    NULL,
    '{"operator":"payload_value","keys":["evaluated_runs"],"valueType":"number"}'::jsonb,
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
    'observability-sample-scope'
FROM agentops_signal_sources sources
WHERE sources.code = 'tool_execution_traces'
ON CONFLICT (code) DO UPDATE SET
    display_name = EXCLUDED.display_name,
    category = EXCLUDED.category,
    source_id = EXCLUDED.source_id,
    data_type = EXCLUDED.data_type,
    unit = EXCLUDED.unit,
    frequency = EXCLUDED.frequency,
    description = EXCLUDED.description,
    owner = EXCLUDED.owner,
    domains = EXCLUDED.domains,
    formula_config = EXCLUDED.formula_config,
    signal_type = EXCLUDED.signal_type,
    status = EXCLUDED.status,
    changed_by = EXCLUDED.changed_by,
    updated_at = NOW();

DELETE FROM agentops_raw_signal_metric_links links
USING agentops_raw_signals signals, agentops_metric_definitions metrics
WHERE links.signal_id = signals.id
  AND links.metric_id = metrics.id
  AND signals.code = 'runs'
  AND metrics.code IN ('run_lineage_completeness', 'prompt_version_coverage');

WITH formula_seed(metric_code, expression) AS (
    VALUES
        ('run_lineage_completeness', 'runs_with_lineage / evaluated_runs'),
        ('prompt_version_coverage', 'runs_with_prompt_version / evaluated_runs')
)
UPDATE agentops_metric_definitions metrics
SET formula = formula_seed.expression,
    formula_config = (COALESCE(metrics.formula_config, '{}'::jsonb)
            - 'operator' - 'numerator' - 'denominator')
            || jsonb_build_object('expression', formula_seed.expression),
    changed_by = 'observability-sample-scope',
    updated_at = NOW()
FROM formula_seed
WHERE metrics.code = formula_seed.metric_code;

UPDATE agentops_metric_definitions
SET formula = 'requirement_link_count / expected_link_count',
    formula_config = (COALESCE(formula_config, '{}'::jsonb)
            - 'operator' - 'numerator' - 'denominator')
            || '{"expression":"requirement_link_count / expected_link_count"}'::jsonb,
    changed_by = 'observability-sample-scope',
    updated_at = NOW()
WHERE code = 'traceability_completeness';

WITH link_seed(metric_code, signal_code) AS (
    VALUES
        ('run_lineage_completeness', 'evaluated_runs'),
        ('prompt_version_coverage', 'evaluated_runs')
)
INSERT INTO agentops_raw_signal_metric_links (signal_id, metric_id, role, confidence)
SELECT
    signals.id,
    metrics.id,
    'primary',
    0.990
FROM link_seed
JOIN agentops_raw_signals signals ON signals.code = link_seed.signal_code
JOIN agentops_metric_definitions metrics ON metrics.code = link_seed.metric_code
ON CONFLICT (signal_id, metric_id, role) DO UPDATE SET
    confidence = EXCLUDED.confidence;
