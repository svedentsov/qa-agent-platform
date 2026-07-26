WITH signal_seed (
    id, code, display_name, data_type, unit, description, formula_config
) AS (
    VALUES
        (
            '60000000-0000-0000-0000-000000000443'::uuid,
            'contradiction_pairs',
            'Пары документов с противоречиями',
            'integer',
            'pairs',
            'Количество проверенных пар документов, для которых агент подтвердил противоречие.',
            '{"operator":"payload_value","keys":["contradictionPairs","contradiction_pairs"],"valueType":"number"}'::jsonb
        ),
        (
            '60000000-0000-0000-0000-000000000444'::uuid,
            'checked_pairs',
            'Проверенные пары документов',
            'integer',
            'pairs',
            'Количество пар документов, фактически проверенных агентом согласованности.',
            '{"operator":"payload_value","keys":["checkedPairs","checked_pairs"],"valueType":"number"}'::jsonb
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
    'knowledge_consistency',
    sources.id,
    signal_seed.data_type,
    signal_seed.unit,
    'per_run',
    FALSE,
    signal_seed.description,
    'knowledge-quality',
    '["RAG","Knowledge"]'::jsonb,
    '["cross_source_consistency"]'::jsonb,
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
    'cross-source-consistency-runtime'
FROM signal_seed
JOIN agentops_signal_sources sources ON sources.code = 'model_response'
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
    source_signal_codes = EXCLUDED.source_signal_codes,
    formula = EXCLUDED.formula,
    formula_config = EXCLUDED.formula_config,
    signal_type = EXCLUDED.signal_type,
    status = EXCLUDED.status,
    changed_by = EXCLUDED.changed_by,
    updated_at = NOW();

WITH link_seed(signal_code, role, confidence) AS (
    VALUES
        ('contradiction_pairs', 'primary', 0.990),
        ('checked_pairs', 'primary', 0.990)
)
INSERT INTO agentops_raw_signal_metric_links (signal_id, metric_id, role, confidence)
SELECT
    signals.id,
    metrics.id,
    link_seed.role,
    link_seed.confidence
FROM link_seed
JOIN agentops_raw_signals signals ON signals.code = link_seed.signal_code
JOIN agentops_metric_definitions metrics ON metrics.code = 'cross_source_consistency'
ON CONFLICT (signal_id, metric_id, role) DO UPDATE SET
    confidence = EXCLUDED.confidence;
