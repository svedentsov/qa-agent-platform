WITH signal_seed(id, code, display_name, description) AS (
    VALUES
        (
            '60000000-0000-0000-0000-000000000488'::uuid,
            'covered_requirements',
            'Покрытые требования',
            'Количество уникальных требований, для которых существует подтверждённое покрытие.'
        ),
        (
            '60000000-0000-0000-0000-000000000489'::uuid,
            'total_requirements',
            'Требования в выборке',
            'Общее количество уникальных требований в оцениваемой выборке.'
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
    'requirements_coverage',
    sources.id,
    'number',
    'count',
    'per_run',
    FALSE,
    signal_seed.description,
    'quality-engineering',
    '["Coverage","Traceability"]'::jsonb,
    '["requirements_coverage"]'::jsonb,
    '[]'::jsonb,
    NULL,
    jsonb_build_object(
        'operator', 'payload_value',
        'keys', jsonb_build_array(signal_seed.code),
        'valueType', 'number'
    ),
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
    'requirements-coverage-operands'
FROM signal_seed
JOIN agentops_signal_sources sources ON sources.code = 'traceability_graph'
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
    derived_signal_codes = EXCLUDED.derived_signal_codes,
    formula_config = EXCLUDED.formula_config,
    signal_type = EXCLUDED.signal_type,
    status = EXCLUDED.status,
    changed_by = EXCLUDED.changed_by,
    updated_at = NOW();

UPDATE agentops_raw_signals
SET formula = 'covered_requirements / total_requirements',
    formula_config = '{"expression":"covered_requirements / total_requirements","description":"Доля уникальных требований с подтверждённым покрытием"}'::jsonb,
    source_signal_codes = '["covered_requirements","total_requirements"]'::jsonb,
    derived_signal_codes = '[]'::jsonb,
    signal_type = 'derived',
    changed_by = 'requirements-coverage-operands',
    updated_at = NOW()
WHERE code = 'requirements_coverage';

UPDATE agentops_metric_definitions
SET formula = 'covered_requirements / total_requirements',
    formula_config = (COALESCE(formula_config, '{}'::jsonb)
            - 'operator' - 'numerator' - 'denominator' - 'sourceSignalCodes')
            || '{
                "expression":"covered_requirements / total_requirements",
                "sourceSignalCodes":["covered_requirements","total_requirements"],
                "description":"Доля уникальных требований с подтверждённым покрытием"
            }'::jsonb,
    changed_by = 'requirements-coverage-operands',
    updated_at = NOW()
WHERE code = 'requirements_coverage';

DELETE FROM agentops_raw_signal_metric_links links
USING agentops_raw_signals signals, agentops_metric_definitions metrics
WHERE links.signal_id = signals.id
  AND links.metric_id = metrics.id
  AND signals.code = 'requirement_link_count'
  AND metrics.code = 'requirements_coverage';

WITH link_seed(metric_code, signal_code) AS (
    VALUES
        ('requirements_coverage', 'covered_requirements'),
        ('requirements_coverage', 'total_requirements')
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
