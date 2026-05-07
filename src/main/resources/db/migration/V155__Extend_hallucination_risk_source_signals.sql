-- Runtime-oriented signals required by the Hallucination Risk detail dashboard.
-- No sample_values are seeded here: values must come from runtime collectors/snapshots.
WITH signal_seed (
    id, code, display_name, category, source_code, data_type, unit, frequency, is_required,
    description, owner, domains, derived_signal_codes, source_signal_codes, formula, formula_config
) AS (
    VALUES
    ('60000000-0000-0000-0000-000000000155'::uuid, 'source_attribution_score', 'Точность атрибуции источников', 'model_response', 'model_response', 'decimal', 'ratio', 'per_run', FALSE,
     'Доля утверждений, корректно привязанных к источнику evidence.', 'ml-quality', '["QA","Knowledge","Safety"]'::jsonb,
     '["hallucination_rate"]'::jsonb, '["citation_count","answer_claim_count"]'::jsonb,
     'correct_source_attributions / answer_claim_count',
     '{"operator":"ratio","numerator":"correct_source_attributions","denominator":"answer_claim_count"}'::jsonb),
    ('60000000-0000-0000-0000-000000000156'::uuid, 'factual_consistency_score', 'Фактическая согласованность', 'model_response', 'model_response', 'decimal', 'ratio', 'per_run', FALSE,
     'Оценка согласованности ответа с проверяемыми фактами и retrieved evidence.', 'ml-quality', '["QA","Knowledge","Safety"]'::jsonb,
     '["hallucination_rate"]'::jsonb, '["answer_claim_count"]'::jsonb,
     'factual_consistent_claims / answer_claim_count',
     '{"operator":"ratio","numerator":"factual_consistent_claims","denominator":"answer_claim_count"}'::jsonb),
    ('60000000-0000-0000-0000-000000000157'::uuid, 'contradiction_flag', 'Флаг противоречия', 'model_response', 'model_response', 'boolean', 'flag', 'per_run', FALSE,
     'Флаг наличия противоречия между ответом, источниками или предыдущими утверждениями.', 'ml-quality', '["QA","Safety"]'::jsonb,
     '["hallucination_rate"]'::jsonb, '[]'::jsonb,
     NULL,
     '{}'::jsonb),
    ('60000000-0000-0000-0000-000000000158'::uuid, 'unsupported_claim_score', 'Оценка неподтвержденных утверждений', 'model_response', 'model_response', 'decimal', 'ratio', 'per_run', FALSE,
     'Нормализованный score риска неподтвержденных утверждений с учетом количества claims.', 'ml-quality', '["QA","Knowledge","Safety"]'::jsonb,
     '["hallucination_rate"]'::jsonb, '["unsupported_claim_count","answer_claim_count"]'::jsonb,
     'unsupported_claim_count / answer_claim_count',
     '{"operator":"ratio","numerator":"unsupported_claim_count","denominator":"answer_claim_count"}'::jsonb)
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
    signal_seed.category,
    sources.id,
    signal_seed.data_type,
    signal_seed.unit,
    signal_seed.frequency,
    signal_seed.is_required,
    signal_seed.description,
    signal_seed.owner,
    signal_seed.domains,
    signal_seed.derived_signal_codes,
    signal_seed.source_signal_codes,
    signal_seed.formula,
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
    CASE WHEN jsonb_array_length(signal_seed.source_signal_codes) > 0 THEN 'derived' ELSE 'raw' END,
    'active',
    NULL,
    '{
      "missingRateWarning": 0.0002,
      "missingRateCritical": 0.0050,
      "freshnessWarningSeconds": 300,
      "freshnessCriticalSeconds": 900,
      "volumeDeltaWarningPercent": 20
    }'::jsonb,
    'agentops-hallucination-risk-dashboard'
FROM signal_seed
JOIN agentops_signal_sources sources ON sources.code = signal_seed.source_code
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
    sample_values = '[]'::jsonb,
    changed_by = EXCLUDED.changed_by,
    updated_at = NOW();

UPDATE agentops_raw_signals
SET derived_signal_codes = (
    SELECT to_jsonb(array_agg(DISTINCT value ORDER BY value))
    FROM (
        SELECT jsonb_array_elements_text(COALESCE(agentops_raw_signals.derived_signal_codes, '[]'::jsonb)) AS value
        UNION ALL
        SELECT seed.derived_code AS value
    ) merged
)
FROM (
    VALUES
        ('citation_count', 'source_attribution_score'),
        ('answer_claim_count', 'source_attribution_score'),
        ('answer_claim_count', 'factual_consistency_score'),
        ('unsupported_claim_count', 'unsupported_claim_score'),
        ('answer_claim_count', 'unsupported_claim_score')
) AS seed(source_code, derived_code)
WHERE agentops_raw_signals.code = seed.source_code;

WITH link_seed(signal_code, metric_code, role, confidence) AS (
    VALUES
        ('source_attribution_score', 'hallucination_risk', 'supporting', 0.910),
        ('factual_consistency_score', 'hallucination_risk', 'primary', 0.940),
        ('contradiction_flag', 'hallucination_risk', 'primary', 0.950),
        ('unsupported_claim_score', 'hallucination_risk', 'primary', 0.970),
        ('unsupported_claim_rate', 'hallucination_risk', 'primary', 0.970)
)
INSERT INTO agentops_raw_signal_metric_links (signal_id, metric_id, role, confidence)
SELECT
    signals.id,
    metrics.id,
    link_seed.role,
    link_seed.confidence
FROM link_seed
JOIN agentops_raw_signals signals ON signals.code = link_seed.signal_code
JOIN agentops_metric_definitions metrics ON metrics.code = link_seed.metric_code
ON CONFLICT (signal_id, metric_id, role) DO UPDATE SET
    confidence = EXCLUDED.confidence;
